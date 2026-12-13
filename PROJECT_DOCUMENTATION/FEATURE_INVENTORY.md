# Feature Inventory — SMS Forward

All features below were discovered by inspecting the complete source tree and XML layouts. Statuses follow the strict verification rubric (`COMPLETE`, `PARTIALLY IMPLEMENTED`, `NOT IMPLEMENTED`, `BROKEN`, `UNKNOWN`).

---

## Summary Table

| # | Feature | Status |
| :--- | :--- | :--- |
| 1 | Onboarding & Welcome Flow | COMPLETE |
| 2 | Incoming SMS Capture & Multi-part Assembly | COMPLETE |
| 3 | SMS-to-SMS Forwarding (Dual SIM) | COMPLETE |
| 4 | SMS-to-Telegram Group Forwarding | COMPLETE |
| 5 | Master Forwarding Control & Route Validation | COMPLETE |
| 6 | Loop Protection | PARTIALLY IMPLEMENTED |
| 7 | Phone Number Normalization & Country Catalog | PARTIALLY IMPLEMENTED |
| 8 | App Lock (6-Digit PIN & Brute-Force Cooldown) | COMPLETE |
| 9 | Change / Disable 6-Digit PIN (Current PIN Check) | COMPLETE |
| 10 | Destructive App Reset ("Forgot PIN") | COMPLETE |
| 11 | Synthetic Route Testing (Test SMS / Test Telegram) | COMPLETE |
| 12 | Live Generic Delivery Status Tracking | COMPLETE |
| 13 | Permissions Inspection & Runtime Guidance | COMPLETE |
| 14 | Dark / Light Appearance Toggle | COMPLETE |
| 15 | App Information Screen | COMPLETE |
| 16 | Multiple SMS Destinations / Allowlist-Blocklist | NOT IMPLEMENTED |

---

## Detailed Feature Specifications

### 1. Onboarding & Welcome Flow
- **Purpose**: Introduce the app on first launch, obtain privacy notice acknowledgment, request runtime permissions (`RECEIVE_SMS`, `READ_PHONE_STATE`, `SEND_SMS`), and resolve initial SIM subscription ID.
- **User Workflow**: User opens app when `privacyConsentAccepted == false` → views `screen_welcome` → taps "Get Started →" → grants/denies runtime permission dialog → transitions to `HOME` (with guidance dialog if permissions denied).
- **Related Screens**: `Screen.WELCOME` (`screen_welcome.xml`).
- **Related Source Files**: `MainActivity.kt` (`btnWelcomeGetStarted`, `completeWelcomeAndOpenHome`, `onRequestPermissionsResult`), `strings.xml`.
- **Backend Implementation**: Local only (`SecureSettingsStore`).
- **Database Dependencies**: `config.enc` (`privacyConsentAccepted`).
- **API Dependencies**: Android `Activity.requestPermissions()`.
- **Authentication Requirements**: None (pre-setup).
- **Current Implementation Status**: **COMPLETE**
  - *Verification Notes*: `screen_welcome.xml` renders the full 4-bullet `@string/privacy_notice_body` notice, explains permissions beforehand, and requests runtime SMS/Phone permissions on `"I Understand & Continue →"`.

---

### 2. Incoming SMS Capture & Multi-part Assembly
- **Purpose**: Intercept incoming SMS broadcasts from any SIM in real time without running a permanent foreground service.
- **User Workflow**: Runs automatically in the background whenever an SMS arrives on the device.
- **Related Screens**: None (background broadcast receiver).
- **Related Source Files**: `SmsReceiver.kt`, `SmsForwardApp.kt` (`dispatchIncomingSms`), `AndroidManifest.xml`.
- **Backend Implementation**: Manifest `<receiver>` for `android.provider.Telephony.SMS_RECEIVED` protected by `android.permission.BROADCAST_SMS`; uses `goAsync()` and a bounded 2-thread executor with an 8,000 ms hard deadline.
- **Database Dependencies**: Reads `config.enc` via `SecureSettingsStore`; writes generic status to `StatusStore`.
- **API Dependencies**: `Telephony.Sms.Intents.getMessagesFromIntent()`.
- **Authentication Requirements**: System-level `BROADCAST_SMS` permission on sender; runtime `RECEIVE_SMS` permission granted by user. Works even while App Lock is locked.
- **Current Implementation Status**: **COMPLETE**
  - *Verification Notes*: Handles null/empty PDUs, concatenates multi-part message bodies, enforces 8s deadline cancellation, and safely calls `pendingResult.finish()` in `finally` and overload/exception branches.

---

### 3. SMS-to-SMS Forwarding (Dual SIM)
- **Purpose**: Forward incoming SMS messages (`"Fwd from <sender>:\n<body>"`) to a configured destination phone number via a chosen SIM slot (SIM 1 or SIM 2).
- **User Workflow**: User configures destination number and SIM slot on `SETUP` or `FORWARD_TO_SMS`, enables SMS Forwarding and Master Forwarding. Incoming SMS are divided and sent via `SmsManager`.
- **Related Screens**: `Screen.HOME`, `Screen.SETUP`, `Screen.FORWARD_TO_SMS`.
- **Related Source Files**: `SmsForwardEngine.kt`, `SmsRouteSender.kt`, `SmsSentReceiver.kt`, `MainActivity.kt`.
- **Backend Implementation**: `SmsRouteSender.send()` verifies `SEND_SMS` + `READ_PHONE_STATE`, resolves active `SubscriptionInfo` matching both `selectedSubscriptionId` and `selectedSimSlot` (failing closed if SIM changed/missing), divides long SMS via `SmsManager.divideMessage()`, and sends via `sendTextMessage()` or `sendMultipartTextMessage()` with `PendingIntent` callbacks to `SmsSentReceiver`.
- **Database Dependencies**: `config.enc` (`smsEnabled`, `destinationNumber`, `selectedSimSlot`, `selectedSubscriptionId`); `StatusStore`.
- **API Dependencies**: Android `SubscriptionManager`, `SmsManager`.
- **Authentication Requirements**: Unlocked UI session to configure; `SEND_SMS` + `READ_PHONE_STATE` permissions at runtime.
- **Current Implementation Status**: **COMPLETE**
  - *Verification Notes*: Fully wired end-to-end. *Operational caveat*: `SmsSentReceiver` tracks multipart completion in memory (`LinkedHashMap` max 32 entries), so if the process is killed between multipart carrier callbacks, final carrier status for that multipart send could be missed.

---

### 4. SMS-to-Telegram Group Forwarding
- **Purpose**: Forward incoming SMS messages to a Telegram group/chat using a BotFather token and numeric chat ID.
- **User Workflow**: User enters bot token and chat ID on `TELEGRAM` screen, enables Telegram Forwarding and Master Forwarding. Incoming SMS are split into ≤4,000-char chunks (max 4 parts) and POSTed to Telegram.
- **Related Screens**: `Screen.HOME`, `Screen.SETUP`, `Screen.TELEGRAM`.
- **Related Source Files**: `TelegramSender.kt`, `MessageFormatter.kt`, `SmsForwardEngine.kt`, `MainActivity.kt`.
- **Backend Implementation**: Sequential HTTPS `POST` requests to `https://api.telegram.org/bot<token>/sendMessage` via `HttpsURLConnection` within the remaining 8s broadcast deadline (`deadlineProviderMs`), checking HTTP status (including 429) and JSON `ok` field.
- **Database Dependencies**: `config.enc` (`telegramEnabled`, `telegramBotToken`, `telegramChatId`); `StatusStore`.
- **API Dependencies**: Telegram Bot API (`sendMessage`), `INTERNET` permission.
- **Authentication Requirements**: Telegram Bot Token; App Lock unlock to view/edit settings.
- **Current Implementation Status**: **COMPLETE**
  - *Verification Notes*: Fully wired with token masking (`AsteriskTransformationMethod` + `TOKEN_MASK_PLACEHOLDER`), AES-GCM encryption at rest, chunking bounds, and deadline enforcement. *Minor UI glitch*: `refreshTelegramScreen()` does not reset `llTgStatusBanner` to `"Not tested"` when re-entering the screen.

---

### 5. Master Forwarding Control & Route Validation
- **Purpose**: Provide a single master switch to pause/resume all forwarding, enforced by strict validation requiring at least one valid, enabled route.
- **User Workflow**: User toggles Master switch on `HOME`. If neither SMS nor Telegram is enabled & valid, an alert dialog prompts the user to open `SETUP`. Disabling the last active route automatically turns `masterEnabled` off.
- **Related Screens**: `Screen.HOME`.
- **Related Source Files**: `SettingsModel.kt` (`SettingsValidator`), `MainActivity.kt` (`handleMasterToggle`, `handleSmsToggle`, `handleTelegramToggle`), `SmsForwardEngine.kt`.
- **Backend Implementation**: Enforced both in UI (`MainActivity`) and at runtime (`SmsForwardEngine.handleIncoming`).
- **Database Dependencies**: `config.enc` (`masterEnabled`).
- **API Dependencies**: None.
- **Authentication Requirements**: Unlocked UI session to toggle.
- **Current Implementation Status**: **COMPLETE**

---

### 6. Loop Protection
- **Purpose**: Prevent infinite SMS forwarding loops when the configured destination phone number sends an SMS back to the device.
- **User Workflow**: Enabled by default (`loopProtectionEnabled = true`). User can toggle on `HOME` or `SETUP`.
- **Related Screens**: `Screen.HOME`, `Screen.SETUP`.
- **Related Source Files**: `LoopProtection.kt`, `PhoneNormalizer.kt`, `SmsForwardEngine.kt`, `MainActivity.kt`.
- **Backend Implementation**: `LoopProtection.shouldSuppress()` normalizes incoming sender and configured `destinationNumber` to E.164 and suppresses all forwarding (both SMS and Telegram) on match.
- **Database Dependencies**: `config.enc` (`loopProtectionEnabled`, `destinationNumber`, `defaultCountryCallingCode`).
- **API Dependencies**: None.
- **Authentication Requirements**: Unlocked UI session to toggle.
- **Current Implementation Status**: **PARTIALLY IMPLEMENTED**
  - *Verification Notes*: E.164 phone matching against `destinationNumber` works and is unit tested (`LoopProtectionTest`). However, it does not detect indirect loops (e.g., forwarding through a third number, carrier gateway, or alphanumeric sender) and does not inspect `"Fwd from "` prefixes; also, if `destinationNumber` is not set (e.g., Telegram-only mode), loop protection is a no-op.

---

### 7. Phone Number Normalization & Country Catalog
- **Purpose**: Normalize national and international phone numbers to E.164 format according to the user's selected country, while preserving alphanumeric sender IDs (e.g., `AD-HDFCBK`).
- **User Workflow**: User picks Country Code in `SETUP` or `FORWARD_TO_SMS` (26-country dialog) and enters destination number.
- **Related Screens**: `Screen.SETUP`, `Screen.FORWARD_TO_SMS`.
- **Related Source Files**: `CountryCatalog.kt`, `PhoneNormalizer.kt`, `MainActivity.kt` (`showCountryPickerDialog`, `saveSmsDestinationInput`).
- **Backend Implementation**: Local domain logic; `PhoneNormalizerTest` verifies India (`+91`), US (`+1`), UK (`+44`), explicit `+E164`, and alphanumeric IDs.
- **Database Dependencies**: `config.enc` (`defaultCountryCallingCode`, `destinationNumber`).
- **API Dependencies**: None.
- **Authentication Requirements**: Unlocked UI session to edit.
- **Current Implementation Status**: **PARTIALLY IMPLEMENTED**
  - *Verification Notes*: Country ISO disambiguation (`defaultCountryIso`) is now persisted so `US (+1)` and `CA (+1)` round-trip accurately (`CountryCatalog.resolve`). `PhoneNormalizer.parseConfiguredList()` remains unused in production (single destination only).

---

### 8. App Lock (6-Digit PIN & Brute-Force Cooldown)
- **Purpose**: Optionally lock the app UI behind a 6-digit PIN with Keystore-backed PBKDF2 + HMAC verification and tamper-resistant monotonic cooldowns.
- **User Workflow**: User enables PIN in `SETTINGS` → `CREATE_CHANGE_PIN` (custom keypad, no system keyboard). On subsequent launches, screen-off, or backgrounding, `APP_LOCK` blocks UI until valid 6-digit PIN is entered. Can also be turned off in `SETTINGS`.
- **Related Screens**: `Screen.APP_LOCK`, `Screen.SETTINGS`, `Screen.CREATE_CHANGE_PIN`.
- **Related Source Files**: `PinManager.kt`, `PinCooldownPolicy.kt`, `KeystoreCrypto.kt`, `SmsForwardApp.kt` (`SessionLockManager`, `ActivityLifecycleCallbacks`, `screenOffReceiver`), `MainActivity.kt`.
- **Backend Implementation**: `PBKDF2WithHmacSHA256` (120k iterations) + Android Keystore `HmacSHA256` + AES-256-GCM encrypted files (`pin_verifier.enc`, `pin_state.enc`). Monotonic `elapsedRealtime()` + `Settings.Global.BOOT_COUNT` prevents clock-skew bypass. `FLAG_SECURE` prevents screenshots.
- **Database Dependencies**: `pin_verifier.enc`, `pin_state.enc`, `config.enc` (`appLockEnabled`).
- **API Dependencies**: `AndroidKeyStore`, `Settings.Global.BOOT_COUNT`.
- **Authentication Requirements**: 6-digit PIN when `appLockEnabled && pinManager.hasPin()`.
- **Current Implementation Status**: **COMPLETE**
  - *Verification Notes*: Cryptographic verifier and monotonic cooldown work as designed; PIN verification/creation runs asynchronously off the UI thread using `CharArray(6)` buffers, fail-open `config.enc` desync is guarded by `hasPin()`, and attempt counters accurately distinguish `1..4` attempts before cooldown from `5+`.

---

### 9. Change / Disable 6-Digit PIN (Current PIN Check)
- **Purpose**: Allow an authenticated user in Settings to change or turn off App Lock only after verifying the current 6-digit PIN.
- **User Workflow**: User taps "App Lock" in `SETTINGS` → selects "Change 6-Digit PIN" or "Turn Off App Lock" → verifies current PIN → enters & confirms new PIN (for change) or disables App Lock.
- **Related Screens**: `Screen.SETTINGS`, `Screen.CREATE_CHANGE_PIN`.
- **Related Source Files**: `MainActivity.kt` (`handleAppLockRowClick`, `handleCompletedPinStep`), `PinManager.kt` (`changePin`, `verifyPin`).
- **Backend Implementation**: `PinManager.verifyPin()` checks current PIN first, and `PinManager.changePin(currentPin, newPin)` atomically verifies and rotates the verifier.
- **Database Dependencies**: `pin_verifier.enc`, `pin_state.enc`.
- **API Dependencies**: None.
- **Authentication Requirements**: Current 6-digit PIN verification required.
- **Current Implementation Status**: **COMPLETE**
  - *Verification Notes*: Wired end-to-end with step-by-step UI (`PinFlowMode.CHANGE`, `PinFlowMode.DISABLE`) and async PBKDF2 execution.

---

### 10. Destructive App Reset ("Forgot PIN")
- **Purpose**: Provide an explicit recovery path when a user forgets their PIN (since there is no backdoor or master PIN) by wiping all credentials, PIN data, and settings.
- **User Workflow**: User taps "Forgot PIN? Reset App" on `APP_LOCK` → confirms destructive dialog → app deletes `config.enc`, `pin_verifier.enc`, `pin_state.enc`, `StatusStore`, and Keystore keys → returns to `WELCOME`.
- **Related Screens**: `Screen.APP_LOCK` → `Screen.WELCOME`.
- **Related Source Files**: `MainActivity.kt` (`confirmDestructiveReset`), `SmsForwardApp.kt` (`resetEverything`), `KeystoreCrypto.kt` (`deleteKeys`).
- **Backend Implementation**: Local file & Keystore deletion.
- **Database Dependencies**: Clears `config.enc`, `pin_verifier.enc`, `pin_state.enc`, `generic_status_prefs`, and Android Keystore aliases. (Does not reset `ui_theme_prefs` night mode preference.)
- **API Dependencies**: `AndroidKeyStore.deleteEntry()`.
- **Authentication Requirements**: None (destructive reset from lock screen).
- **Current Implementation Status**: **COMPLETE**

---

### 11. Synthetic Route Testing (Test SMS / Test Telegram)
- **Purpose**: Allow users to verify SMS and Telegram configurations with synthetic test messages containing no real user SMS data.
- **User Workflow**: User taps "Test SMS" on `FORWARD_TO_SMS` or "Test Connection" on `TELEGRAM`.
- **Related Screens**: `Screen.FORWARD_TO_SMS`, `Screen.TELEGRAM`.
- **Related Source Files**: `MainActivity.kt` (`handleTestSms`, `handleTestTelegram`), `SmsForwardEngine.kt` (`sendTestSms`, `sendTestTelegram`).
- **Backend Implementation**:
  - `sendTestSms`: Sends `"Fwd from SMS-FORWARD-TEST:\nSynthetic test SMS from SMS Forward (no sensitive data)."` via `SmsRouteSender`.
  - `sendTestTelegram`: Sends synthetic test message asynchronously on `forwardExecutor` via `TelegramSender` and updates banner + `StatusStore`.
- **Database Dependencies**: Reads/saves current route input in `config.enc`; writes test outcome to `StatusStore`.
- **API Dependencies**: `SmsManager`, Telegram Bot API `sendMessage`.
- **Authentication Requirements**: Unlocked UI session; required permissions (`SEND_SMS`/`READ_PHONE_STATE` for SMS, `INTERNET` for Telegram).
- **Current Implementation Status**: **COMPLETE**
  - *Verification Notes*: Both `sendTestSms` and `sendTestTelegram` execute asynchronously via `SmsForwardApp.runUiBackgroundTask` with inline status banners, and `refreshTelegramScreen()` / input edits reset the status banner cleanly to `"Not tested"`.

---

### 12. Live Generic Delivery Status Tracking
- **Purpose**: Display the most recent generic SMS and Telegram delivery outcomes and timestamps (`HH:mm`) on the Home screen without persisting any SMS content, senders, or destinations.
- **User Workflow**: User views `tvHomeLatestStatus` on `HOME`; updates automatically via `SharedPreferences.OnSharedPreferenceChangeListener` when `SmsReceiver`, `SmsSentReceiver`, or `TelegramSender` finishes.
- **Related Screens**: `Screen.HOME`.
- **Related Source Files**: `StatusStore.kt`, `MainActivity.kt` (`statusChangeListener`, `refreshHome`), `SmsRouteSender.kt`, `SmsSentReceiver.kt`, `SmsForwardEngine.kt`.
- **Backend Implementation**: `SharedPreferences` (`generic_status_prefs`).
- **Database Dependencies**: `generic_status_prefs`.
- **API Dependencies**: None.
- **Authentication Requirements**: Unlocked UI session to view `HOME`.
- **Current Implementation Status**: **COMPLETE**

---

### 13. Permissions Inspection & Runtime Guidance
- **Purpose**: Display live grant status of all 4 manifest permissions and help sideloaded APK users bypass Android 14/15 "Restricted settings" blocks.
- **User Workflow**: User taps Permissions row on `HOME` or `SETTINGS` → views statuses (`RECEIVE_SMS`, `SEND_SMS`, `READ_PHONE_STATE`, `INTERNET`) → taps "Grant Missing Permissions" or "Open App Permissions".
- **Related Screens**: `Screen.PERMISSIONS`, `Screen.HOME`, `Screen.SETTINGS`.
- **Related Source Files**: `MainActivity.kt` (`refreshPermissionsScreen`, `requestMissingPermissions`, `openAppDetailsSettings`, `showPermissionsGuidanceDialog`).
- **Backend Implementation**: Runtime `checkSelfPermission` + `requestPermissions` + `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`.
- **Database Dependencies**: Updates `selectedSubscriptionId` in `config.enc` if `READ_PHONE_STATE` is newly granted.
- **API Dependencies**: Android Permissions API.
- **Authentication Requirements**: Unlocked UI session.
- **Current Implementation Status**: **COMPLETE**

---

### 14. Dark / Light Appearance Toggle
- **Purpose**: Allow users to switch between Light and Dark themes immediately and persist preference across app restarts.
- **User Workflow**: User toggles "Dark / Light Mode" switch in `SETTINGS`.
- **Related Screens**: `Screen.SETTINGS` (applies app-wide via `AppCompatDelegate.setDefaultNightMode`).
- **Related Source Files**: `MainActivity.kt`, `SmsForwardApp.kt` (`getNightModePreference`, `setNightModePreference`, `applySavedNightMode`), `res/values/colors.xml`, `res/values-night/colors.xml`.
- **Backend Implementation**: `SharedPreferences` (`ui_theme_prefs`).
- **Database Dependencies**: `ui_theme_prefs`.
- **API Dependencies**: `AppCompatDelegate`.
- **Authentication Requirements**: Unlocked UI session.
- **Current Implementation Status**: **COMPLETE**

---

### 15. App Information Screen
- **Purpose**: Display package name, version name, build code, and static architectural notes.
- **User Workflow**: User taps "App Information" in `SETTINGS`.
- **Related Screens**: `Screen.APP_INFO`.
- **Related Source Files**: `MainActivity.kt` (`refreshAppInfoScreen`), `screen_app_information.xml`.
- **Backend Implementation**: `PackageManager.getPackageInfo()`.
- **Database Dependencies**: None.
- **API Dependencies**: Android `PackageManager`.
- **Authentication Requirements**: Unlocked UI session.
- **Current Implementation Status**: **COMPLETE**
  - *Note*: `screen_app_information.xml` hardcodes `"Android 14 & 15"` as static text.

---

### 16. Multiple SMS Destinations / Allowlist-Blocklist
- **Purpose**: Allow forwarding to multiple phone numbers or filtering by sender/keywords.
- **User Workflow**: Not exposed anywhere in UI or `SettingsSnapshot`.
- **Related Screens**: None.
- **Related Source Files**: `PhoneNormalizer.kt` (`parseConfiguredList`, `ParsedNumberList`).
- **Backend Implementation**: Helper exists in `PhoneNormalizer.kt` and is unit-tested in `PhoneNormalizerTest.kt`, but `SettingsSnapshot.destinationNumber` is a single `String` and `SmsForwardEngine`/`MainActivity` only handle one number.
- **Database Dependencies**: None.
- **API Dependencies**: None.
- **Authentication Requirements**: N/A.
- **Current Implementation Status**: **NOT IMPLEMENTED**
