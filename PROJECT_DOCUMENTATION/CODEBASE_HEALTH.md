# Codebase Health & Technical Debt — SMS Forward

## 1. Overall Codebase Assessment

The domain, security, storage, engine, and transport layers are cleanly separated, concise, and readable (~1,589 lines across 16 files). In contrast, the UI layer (`MainActivity.kt`, 1,404 lines) is a single-activity monolith containing all 10 screens' view bindings, navigation state, validation glue, and PIN keypad state.

**Build & Test Verification (Observed):**
- `./gradlew testDebugUnitTest --console=plain` **PASSED** (`17` unit tests across 6 test classes: `CountryCatalogTest`: 2, `LoopProtectionTest`: 2, `MessageFormatterTest`: 3, `PhoneNormalizerTest`: 5, `PinCooldownPolicyTest`: 2, `SettingsValidatorTest`: 3 — 0 failures, 0 skipped).
- `./gradlew assembleDebug` **PASSED**.
- `./gradlew lintDebug` reports 2 pre-existing `MissingClass` errors in `AndroidManifest.xml` (`tools:node="remove"` for `androidx.startup.InitializationProvider` and `androidx.profileinstaller.ProfileInstallReceiver`).
- Gradle 9.7.1 emitted a deprecation warning: *"Deprecated Gradle features were used in this build, making it incompatible with Gradle 10."*

---

## 2. Verified Bugs & Behavioral Defects

### Resolved in UX & Security Upgrade
- Fixed `"6 of 5"` PIN attempt copy (`formatIdleFailureCopy`).
- Wired `PinManager.changePin()` and current-PIN verification before disabling App Lock.
- Resolved `+1` Country Picker collision (`defaultCountryIso` + `CountryCatalog.resolve`).
- Reset Telegram and SMS test banners on screen entry and input edits.
- Offloaded PBKDF2 PIN hashing and Test SMS off the main thread onto dedicated `uiBackgroundExecutor`.
- Extracted shared `AtomicFileHelper` and deduplicated `hasPermission()`/`missingPermissions()` helpers.

### Remaining Open Item
- **`SmsSentReceiver` In-Memory Multipart Tracker (`SmsSentReceiver.kt`)**: `trackers` is an in-memory `LinkedHashMap` (max 32). If Android kills the app process between carrier callbacks of a multi-part SMS (`totalParts > 1`), `completedParts` resets to 0 on restart and never reaches `totalParts`.

---

## 3. Performance & Concurrency Concerns

### 1. Synchronous PBKDF2 (120,000 Iterations) on Main UI Thread
- **Severity**: Medium (UI Jank / ANR risk on slower devices)
- **Location**: `MainActivity.kt` (`onLockDigitPressed` line 1146, `handleSaveNewPin` line 1306) → `PinManager.verifyPin()` / `createPin()`
- **Impact**: `PBKDF2WithHmacSHA256` with 120,000 iterations plus Keystore IPC executes synchronously on the Android main thread, blocking UI rendering during PIN entry and setup.
- **Fix**: Offload `verifyPin()` and `createPin()` to `app.runUiBackgroundTask` (or a dedicated single-thread executor) with keypad disablement during verification.

### 2. Synchronous `Test SMS` on Main UI Thread
- **Severity**: Low
- **Location**: `MainActivity.kt` (`handleTestSms` line 1072)
- **Impact**: Calls `app.forwardEngine.sendTestSms(saved)` (which queries `SubscriptionManager` and invokes `SmsManager` IPC) on the main thread, inconsistent with `handleTestTelegram()` which uses `app.runUiBackgroundTask`.

### 3. Sequential Multi-Part Telegram Sending Under 8s Broadcast Budget
- **Severity**: Low (Architectural Constraint)
- **Location**: `SmsForwardEngine.kt` lines 45–70, `TelegramSender.kt` lines 33–49
- **Impact**: If both SMS and a 4-part Telegram message are enabled, SMS dispatch + up to 4 sequential HTTPS POST round trips must complete inside the single 8,000 ms (`BROADCAST_DEADLINE_MS`) `goAsync()` deadline. Under high mobile latency, later parts may time out.

---

## 4. Dead Code, Unused Resources & Duplication

| Item | Location | Status / Note |
| :--- | :--- | :--- |
| `PhoneNormalizer.parseConfiguredList()` & `ParsedNumberList` | `PhoneNormalizer.kt` lines 9–12, 41–58 | Tested in `PhoneNormalizerTest.kt`, unused in production code. |
| `PinManager.changePin()` | `PinManager.kt` lines 131–144 | Never called by `MainActivity.kt`. |
| `@string/privacy_notice_body` | `res/values/strings.xml` line 4 | Defined in XML, never referenced in layouts or Kotlin code. |
| Duplicate atomic file write helper | `PinManager.kt` lines 231–239 & `SecureSettingsStore.kt` lines 71–77 | Identical temp-file + `fd.sync()` + `Files.move(ATOMIC_MOVE)` logic duplicated across both classes. |
| Duplicate `REQUIRED_PERMISSIONS` filtering | `MainActivity.kt` lines 479, 780, 1322 | Permission check/missing filter repeated in 3 places. |
| Unnecessary `refreshHome()` calls | `MainActivity.kt` lines 905, 937 | `handleSmsToggle(false)` and `handleTelegramToggle(false)` call `refreshHome()` even when triggered from `Screen.FORWARD_TO_SMS` or `Screen.TELEGRAM`. |

---

## 5. Test Coverage Gaps

- **Covered (15 unit tests)**: `domain/` pure Kotlin classes (`LoopProtection`, `MessageFormatter`, `PhoneNormalizer`, `PinCooldownPolicy`, `SettingsValidator`).
- **Uncovered (0 tests)**:
  - `CountryCatalog` (notably shared calling code `+1` lookup).
  - `PinManager` & `KeystoreCrypto` & `SecureSettingsStore` (no instrumentation or Robolectric tests).
  - `SmsForwardEngine`, `SmsReceiver`, `SmsRouteSender`, `SmsSentReceiver`, `TelegramSender`.
  - `MainActivity` UI flows, state restoration, and backstack navigation.

---

## 6. Maintainability & Scalability Assessment

- **`MainActivity.kt` Monolith (1,404 lines)**: Mixing 10 screens, ~75 manual `findViewById` fields, custom keypad state, validation, and lifecycle routing in a single Activity makes future UI features harder to maintain and test. Splitting into Fragments (or ViewBinding per screen view) would significantly improve modularity.
- **Single-Target Data Model**: `SettingsSnapshot` supports only one `destinationNumber` and one `telegramChatId`, with no per-rule filtering (`SmsForwardEngine` forwards all incoming SMS). Adding multi-rule routing later will require schema migration in `config.enc`.
- **Hardcoded UI Strings**: Almost all UI strings in layouts (`res/layout/*.xml`) and `MainActivity.kt` are hardcoded in English rather than extracted to `strings.xml`, preventing localization.
