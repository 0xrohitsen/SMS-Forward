# Master Project Context — SMS Forward

> **Primary Reference for All Future Development & AI Coding Agents.**
> Read this file first before modifying any code in `SMS-Forward`.

---

## 1. Complete Technical Understanding

**SMS Forward** (`sms.forward.ask`, v1.0.0) is a minimal, privacy-focused, event-driven Android application (Kotlin, Android 14–15 / API 34–35) that forwards incoming SMS messages in real time to:
1. A configured **destination phone number** via `SmsManager` (Dual-SIM aware: SIM 1 or SIM 2).
2. A configured **Telegram group/chat** via `HttpsURLConnection` (`https://api.telegram.org/bot<token>/sendMessage`).

There is **no backend server**, **no SQL/NoSQL database**, **no cloud backup**, **no foreground service**, and **no SMS message history stored anywhere**.

### Core Architecture & Component Map

| Layer | File(s) | Responsibility |
| :--- | :--- | :--- |
| **App & DI** | `SmsForwardApp.kt` | Service locator; bounded `ThreadPoolExecutor` (2 threads, queue 8); 8,000 ms broadcast `deadlineExecutor`; `SessionLockManager` auto-lock on background & `ACTION_SCREEN_OFF`; theme persistence; `disableAppLock()` & `resetEverything()`. |
| **Broadcast Entry** | `receiver/SmsReceiver.kt` | Manifest receiver (`BROADCAST_SMS` guarded) for `SMS_RECEIVED`; assembles multi-part SMS PDUs; uses `goAsync()` to hand off to `SmsForwardApp.dispatchIncomingSms()`. |
| **Engine** | `engine/SmsForwardEngine.kt` | Loads `SettingsSnapshot`, verifies `masterEnabled` & `SettingsValidator`, evaluates `LoopProtection`, formats `"Fwd from <sender>:\n<body>"`, dispatches SMS & Telegram within the 8s deadline, and runs synthetic tests. |
| **Domain** | `domain/*.kt` | Pure Kotlin models & rules (`SettingsModel`, `PhoneNormalizer`, `LoopProtection`, `MessageFormatter`, `CountryCatalog`, `PinCooldownPolicy`). |
| **Security** | `security/KeystoreCrypto.kt`, `security/PinManager.kt` | Android Keystore AES-256-GCM & HMAC-SHA256; PBKDF2-HMAC-SHA256 (120k iterations, 16B salt); monotonic + `BOOT_COUNT` lockout state. |
| **Storage** | `storage/SecureSettingsStore.kt`, `storage/StatusStore.kt` | Encrypted JSON config (`config.enc`, `ReentrantReadWriteLock` + atomic move); unencrypted generic status `SharedPreferences` (`generic_status_prefs`). |
| **Transport** | `transport/SmsRouteSender.kt`, `SmsSentReceiver.kt`, `TelegramSender.kt` | Dual-SIM fail-closed `SubscriptionManager`/`SmsManager` dispatch + carrier callback tracking; sequential HTTPS `POST` to Telegram with dynamic deadline timeouts. |
| **UI** | `ui/MainActivity.kt` + 11 `res/layout/*.xml` | Single-Activity view-swapping controller with `FLAG_SECURE`, edge-to-edge insets, custom PIN keypads, and 10 screens. |

---

## 2. Important Architectural Decisions (Preserve These)

1. **Event-Driven `BroadcastReceiver` + `goAsync()` (8-Second Deadline)**:
   - No permanent foreground service is used. All forwarding work for an incoming SMS must complete within `SmsForwardApp.BROADCAST_DEADLINE_MS = 8_000L` so Android's ~10s broadcast ANR limit is never breached.
   - `deadlineExecutor` forcibly disconnects `activeConn` and cancels the worker `Future` if 8s elapses.
2. **Zero SMS Content Persistence**:
   - Never persist incoming SMS bodies, sender addresses, or destination numbers in `StatusStore`, logs, or retry queues. `StatusStore` must only ever contain generic outcome phrases + `HH:mm` timestamps.
3. **Keystore Keys Without Biometric/Auth Gate (`setUserAuthenticationRequired(false)`)**:
   - `sms_forward_aes_v1` and `sms_forward_hmac_v1` intentionally do NOT require user unlock so `SmsReceiver` can decrypt `config.enc` and forward SMS while the phone/app is locked.
4. **Fail-Closed Dual-SIM Subscription Binding**:
   - `SmsRouteSender` checks both `selectedSubscriptionId` and `selectedSimSlot` at send time. Never silently fall back to another SIM slot if the selected SIM is missing or swapped (to avoid unexpected carrier charges or routing from the wrong number).
5. **Telegram Plain Text (`parse_mode` Omitted)**:
   - `TelegramSender` sends raw text without `parse_mode` so OTPs/URLs/special characters never fail Telegram Markdown/HTML parsing.
6. **Strict Android 14+ & Backup/Network Hardening**:
   - `minSdk = 34`, `targetSdk = 35`, `allowBackup="false"`, `backup_rules.xml` & `data_extraction_rules.xml` exclude all data, `usesCleartextTraffic="false"`, `FLAG_SECURE` on `MainActivity`.
7. **Minimal Dependency Footprint**:
   - Only `core-ktx`, `appcompat`, `material` in runtime dependencies. Do not add heavy networking, DI, or database libraries unless explicitly requested.

---

## 3. Critical Dependencies & File Contracts

- **Encrypted Files in `context.filesDir`** (must remain backward-compatible when editing `SecureSettingsStore` or `PinManager`):
  - `config.enc` — JSON keys: `privacyConsentAccepted`, `appLockEnabled`, `masterEnabled`, `defaultCountryCallingCode`, `defaultCountryIso`, `smsEnabled`, `destinationNumber`, `selectedSimSlot`, `selectedSubscriptionId`, `telegramEnabled`, `telegramBotToken`, `telegramChatId`, `loopProtectionEnabled`.
  - `pin_verifier.enc` — JSON keys: `salt`, `iterations`, `mac`.
  - `pin_state.enc` — JSON keys: `failedAttempts`, `cooldownRemainingMs`, `lastElapsedMs`, `lastBootCount`.
- **Unencrypted `SharedPreferences`**:
  - `generic_status_prefs`: `last_sms_status`, `last_telegram_status`.
  - `ui_theme_prefs`: `night_mode`.
- **Signing Files**: `app/build.gradle.kts` loads `keystore.properties` (and `release-signing.jks`) or `SIGNING_*` env vars. Never print, inspect, or commit signing secrets.

---

## 4. Known Issues & Remaining Baseline Items

1. **In-Memory Multipart SMS Tracker (`SmsSentReceiver.kt`)**: `trackers` is lost on process death between multipart callbacks (`totalParts > 1`).
2. **Pre-existing Lint Errors (`AndroidManifest.xml`)**: `tools:node="remove"` for `androidx.startup.InitializationProvider` and `androidx.profileinstaller.ProfileInstallReceiver` triggers 2 `MissingClass` errors under `./gradlew lintDebug`.
3. **Unused Multi-Number Helper**: `PhoneNormalizer.parseConfiguredList()` / `ParsedNumberList` is tested in `PhoneNormalizerTest.kt` but unused in production.
4. **Instrumented & Engine Tests**: Automated unit tests cover `domain/` (`17` tests across 6 classes); `security/`, `storage/`, `engine/`, `transport/`, and `ui/` have no automated tests yet.

---

## 5. Development Rules & Instructions for Future AI Coding Agents

1. **Read Documentation First**: Always review `MASTER_PROJECT_CONTEXT.md` and the relevant specialized doc (`DATABASE_ARCHITECTURE.md`, `API_DOCUMENTATION.md`, `SECURITY_AUDIT.md`, `FEATURE_INVENTORY.md`) before making edits.
2. **Preserve Compatibility**: Do not break existing `config.enc`, `pin_verifier.enc`, or `pin_state.enc` JSON schemas—always use backward-compatible `opt*` defaults when adding new fields.
3. **Reuse Existing Domain & Storage Primitives**:
   - Use `PhoneNormalizer` for phone parsing/E.164 normalization.
   - Use `SettingsValidator` for route & master validation.
   - Use `SecureSettingsStore` and `StatusStore` for state (never store PII/SMS content in `StatusStore` or `Log`).
   - Use `SmsForwardApp.runUiBackgroundTask()` for UI-triggered background I/O/crypto.
4. **Respect Security & Privacy Constraints**:
   - Never log SMS bodies, sender numbers, destination numbers, bot tokens, or PINs.
   - Keep `FLAG_SECURE`, `allowBackup="false"`, `usesCleartextTraffic="false"`, and `BROADCAST_SMS` receiver protection intact.
   - Never introduce unnecessary third-party dependencies.
5. **Keep Refactoring Focused**: Do not rewrite `MainActivity.kt` wholesale unless explicitly tasked; keep changes surgical and well-tested.
6. **Verify Before Declaring Done**:
   - Run `./gradlew testDebugUnitTest --console=plain` (and add JVM unit tests for any new domain/logic changes).
   - Run `./gradlew assembleDebug` / `lintDebug` when modifying manifests, resources, or UI code.
7. **Update Documentation**: After any significant feature, schema, security, or workflow change, update the affected files in `PROJECT_DOCUMENTATION/`.
