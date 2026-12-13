# User Workflows & Business Logic — SMS Forward

## 1. App Launch & Session Routing Workflow

Every time `MainActivity.onResume()` runs, `routeForCurrentSessionState()` determines the active screen:

```
App Launch / onResume()
        │
        ▼
[Load SettingsSnapshot from config.enc + check pinManager.hasPin()]
        │
        ├── hasPin && (appLockEnabled || !privacyConsentAccepted) && !sessionLockManager.isUnlocked
        │       └──► Clear sensitive UI fields ──► Screen.APP_LOCK
        │
        ├── privacyConsentAccepted == false ──► Screen.WELCOME
        │
        └── Unlocked (or App Lock disabled)
                └──► If on WELCOME or APP_LOCK → Screen.HOME
                     Else stay on currentScreen
```

### Auto-Lock Triggers (`SmsForwardApp`)
`SessionLockManager.lock()` is invoked automatically on:
1. `Intent.ACTION_SCREEN_OFF` (non-exported broadcast receiver registered in `SmsForwardApp.onCreate()`).
2. `ActivityLifecycleCallbacks.onActivityStopped()`: when `startedActivities` reaches `0` AND `!activity.isChangingConfigurations` (so screen rotation keeps the session unlocked, while backgrounding locks it).
3. App process termination (in-memory `isUnlocked` resets to `false`).

> **Fail-Closed Guard**: Even if `config.enc` is deleted or corrupted while `pin_verifier.enc` exists, `routeForCurrentSessionState()` enforces `Screen.APP_LOCK` before allowing access to `Screen.WELCOME`.

---

## 2. First-Time Onboarding Workflow

1. User starts app for the first time (`privacyConsentAccepted == false`) → sees `Screen.WELCOME` with the full 4-bullet `@string/privacy_notice_body` card and permission pre-explanation.
2. User taps **"I Understand & Continue →"** (`btnWelcomeGetStarted`).
3. App checks `REQUIRED_PERMISSIONS` (`RECEIVE_SMS`, `READ_PHONE_STATE`, `SEND_SMS`) and requests any missing ones.
4. `completeWelcomeAndOpenHome()` saves `privacyConsentAccepted = true` (preserving `appLockEnabled = pinManager.hasPin()`), resolves `selectedSubscriptionId`, unlocks session, and opens `Screen.HOME`.
5. If any permission was denied, `showPermissionsGuidanceDialog("Later")` explains Android 14/15's **"Allow restricted settings"** step, and `Screen.HOME` displays a red readiness banner until granted.

---

## 3. SMS-to-SMS Configuration & Testing Workflow

1. User navigates to **Forward To (SMS)** via `HOME` (clickable SMS destination chip or toggling SMS switch when unconfigured) or `SETUP`.
2. Screen follows **1. Number → 2. SIM → 3. Test → 4. Enable**:
   - Country pill (`tvSmsCountryPill`) opens `CountryCatalog` picker (persisting both `defaultCountryCallingCode` and `defaultCountryIso` so `US` and `CA` stay distinct).
   - `etSmsDestNumber` shows live E.164 normalization feedback via `TextWatcher`.
   - `rgSmsScreenSim` displays live hardware status (`SIM 1 (Ready)` vs `SIM 2 (No SIM)` when `READ_PHONE_STATE` is granted).
   - **Send Test SMS** executes asynchronously via `SmsForwardApp.runUiBackgroundTask()` and updates `llSmsStatusBanner`.
   - Enabling `swSmsScreenEnable` saves the route and prompts `"Start Forwarding Now?"` if `masterEnabled` is still `false`.

---

## 4. Telegram Forwarding Configuration & Testing Workflow

1. User opens **Telegram Forwarding** from `HOME` (TG chip or switch) or `SETUP`.
2. **Token Masking & Status Reset**:
   - Saved tokens appear masked as `"********************"` (`TOKEN_MASK_PLACEHOLDER`) with `AsteriskTransformationMethod`.
   - `refreshTelegramScreen()` and field edits reset `llTgStatusBanner` to `"Not tested"`.
   - Tapping `btnTgClearToken` clears `telegramBotToken`, disables `telegramEnabled` (and `masterEnabled` if SMS is disabled), and updates the banner.
3. Screen follows **1. Bot Token → 2. Chat ID → Test Connection → Enable Telegram Forwarding**, running `sendTestTelegram()` on `uiBackgroundExecutor` and prompting `"Start Forwarding Now?"` when enabled while `masterEnabled` is `false`.

---

## 5. Incoming SMS Forwarding Execution Workflow (Background)

Triggered automatically when the Android OS broadcasts `Telephony.Sms.Intents.SMS_RECEIVED_ACTION`:

1. `SmsReceiver.onReceive()` validates action, calls `goAsync()`, records `receivedAtElapsedMs = SystemClock.elapsedRealtime()`.
2. Extracts `sender` (first non-empty `originatingAddress`) and concatenates `body` across all PDU parts. Ignores if both are empty.
3. Calls `SmsForwardApp.dispatchIncomingSms()`:
   - Schedules `deadlineExecutor` at `receivedAtElapsedMs + 8_000L` to `disconnect()` any active `HttpsURLConnection` and `cancel(true)` the worker `Future`.
   - Submits work to `forwardExecutor` (2 core/max threads, queue size 8). If queue is full (`RejectedExecutionException`), records `"Skipped: overload"` in `StatusStore` and calls `pendingResult.finish()`.
4. Inside `SmsForwardEngine.handleIncoming()`:
   - Decrypts `SettingsSnapshot` from `config.enc`.
   - Stops silently if `!snapshot.masterEnabled` or neither route is enabled+valid (`SettingsValidator`).
   - Normalizes incoming `sender` via `PhoneNormalizer.normalizeSender(sender, defaultCountryCallingCode)`.
   - Evaluates `LoopProtection.shouldSuppress()`: if `loopProtectionEnabled` and `sender` is `NormalizedSender.Phone` matching normalized `destinationNumber`, aborts silently (suppresses **both** SMS and Telegram forwarding for that message).
   - Formats payload: `"Fwd from ${sender.trim().ifEmpty { "Unknown" }}:\n$body"`.
   - If `smsActive` and within deadline: calls `smsRouteSender.send(...)` (catches any throwable so Telegram route still runs).
   - If `telegramActive` and within deadline: calls `telegramSender.send(...)` and records success/failure in `StatusStore`.
5. `finally` block cancels `deadlineTask`, disconnects any remaining connection, and calls `pendingResult.finish()`.
6. Later (asynchronously), the carrier triggers `SmsSentReceiver` for each SMS part, updating `StatusStore` to `"SMS accepted by carrier"` or `"SMS failed: Carrier/radio error"`.

---

## 6. App Lock Setup, Unlock, Change & Reset Workflows

### Enable App Lock
- `SETTINGS` → "App Lock" (when Off) → `CREATE_CHANGE_PIN` (`PinFlowMode.CREATE`): Step 1 of 2 (*Enter New PIN*) → Step 2 of 2 (*Confirm New PIN*) → async `pinManager.createPin()` writes `pin_verifier.enc`, sets `appLockEnabled = true`, and unlocks session.

### Unlock App
- `APP_LOCK` → 6 digits entered into `CharArray(6)` buffer → async `pinManager.verifyPin()`:
  - Checks `PinCooldownPolicy.refreshState()` first. If in cooldown, returns `LockedOut` and disables keypad with 1-second countdown ticker.
  - Otherwise derives PBKDF2-HMAC-SHA256 (120k), computes Keystore HMAC-SHA256, compares with `MessageDigest.isEqual()`.
  - On match: resets failure count, calls `sessionLockManager.unlock()`, routes to `HOME` (or `WELCOME` if consent not yet saved).
  - On mismatch: attempts `1..4` show `"Incorrect PIN (X of 4 before cooldown)"`; attempt `5+` triggers escalating cooldown (`30s` → `60s` → `120s` → `300s` → `600s`).

### Change PIN / Turn Off App Lock
- `SETTINGS` → "App Lock" (when On) → AlertDialog with `"Change 6-Digit PIN"` or `"Turn Off App Lock"`:
  - **Change PIN (`PinFlowMode.CHANGE`)**: Step 1 of 3 (*Verify Current PIN*) → Step 2 of 3 (*Enter New PIN*) → Step 3 of 3 (*Confirm New PIN*) → async `pinManager.changePin(currentPin, newPin)`.
  - **Turn Off App Lock (`PinFlowMode.DISABLE`)**: *Verify Current PIN* → async `pinManager.verifyPin()` → on `Success`, calls `app.disableAppLock()`.

### Forgot PIN (Destructive Reset)
- `APP_LOCK` → `"Forgot PIN? Reset App"` → confirmation dialog → `app.resetEverything()` deletes `config.enc`, `pin_verifier.enc`, `pin_state.enc`, `generic_status_prefs`, and Keystore aliases (`sms_forward_aes_v1`, `sms_forward_hmac_v1`) → clears UI fields → navigates to `WELCOME`.
