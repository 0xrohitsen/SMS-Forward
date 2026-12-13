# Project Structure — SMS Forward

## 1. Root Directory Layout

| Path | Purpose |
| :--- | :--- |
| `build.gradle.kts` | Top-level Gradle plugin declarations (`com.android.application` `8.9.1`, `org.jetbrains.kotlin.android` `2.0.0`). |
| `settings.gradle.kts` | Configures `pluginManagement`, `dependencyResolutionManagement` (`google()`, `mavenCentral()`), and includes `:app`. |
| `gradle.properties` | JVM heap (`-Xmx1536m`), AndroidX enabled, non-transitive `R` classes enabled, official Kotlin code style. |
| `gradlew` / `gradlew.bat` | Gradle wrapper scripts. |
| `gradle/wrapper/` | Gradle wrapper JAR and `gradle-wrapper.properties` (Gradle `9.7.1`). |
| `local.properties` | Local Android SDK path configuration (environment-specific). |
| `keystore.properties` | Release signing configuration properties (sensitive — excluded by `.gitignore`). |
| `release-signing.jks` | Java Keystore used for signing release APKs (sensitive — excluded by `.gitignore`). |
| `.gitignore` | Excludes build outputs, IDE files, `local.properties`, `keystore.properties`, and `*.jks`/`*.keystore`. |
| `app/` | Single Android application module. |

> **Note**: There is currently **no `.gitignore`** file in the repository root.

---

## 2. `app/` Module Structure

| Path | Purpose |
| :--- | :--- |
| `app/build.gradle.kts` | Module configuration (`sms.forward.ask`, `minSdk 34`, `targetSdk 35`, `compileSdk 35`, `versionCode 1`, `versionName "1.0.0"`), release signing loader (`keystore.properties` or env vars), R8 minification/resource shrinking, APK output naming (`SMS-Forward-v1.0.0.apk`), and dependencies. |
| `app/proguard-rules.pro` | R8/ProGuard rules stripping `android.util.Log` calls in release builds. |
| `app/src/main/AndroidManifest.xml` | Declares telephony hardware requirement, permissions (`RECEIVE_SMS`, `SEND_SMS`, `READ_PHONE_STATE`, `INTERNET`), `SmsForwardApp`, `MainActivity`, `SmsReceiver`, `SmsSentReceiver`, and disables backup/cleartext traffic and unnecessary AndroidX startup/profile components. |

---

## 3. Kotlin Source Packages (`app/src/main/java/sms/forward/ask/`)

Total production Kotlin code: **2,993 lines** across **17 files**.

### Application Entry Point
- `SmsForwardApp.kt` (231 lines): Custom `Application` class and manual service locator. Initializes `KeystoreCrypto`, `PinManager`, `SecureSettingsStore`, `StatusStore`, `SessionLockManager`, `SmsRouteSender`, `TelegramSender`, and `SmsForwardEngine`. Manages the bounded background `ThreadPoolExecutor` (2 threads, queue 8), 8-second `deadlineExecutor`, `ActivityLifecycleCallbacks` auto-lock, `ACTION_SCREEN_OFF` receiver, night mode persistence, `disableAppLock()`, and `resetEverything()`. Also defines `SessionLockManager` in the same file.

### `domain/` — Pure Business Logic & Models
- `SettingsModel.kt` (88 lines): Defines `SettingsSnapshot` (all persisted config flags & route parameters), `SettingsValidationResult`, and `SettingsValidator` (regex validation for Telegram BotFather tokens and chat IDs, SMS destination & SIM slot validation, and master switch readiness checks).
- `PhoneNormalizer.kt` (89 lines): Defines `NormalizedSender` (`Phone`, `Alphanumeric`, `Empty`), `ParsedNumberList` (unused in production), and `PhoneNormalizer` (E.164 normalization with strict India `+91` rules and general international rules, plus alphanumeric sender ID preservation).
- `LoopProtection.kt` (21 lines): Compares normalized incoming `NormalizedSender.Phone` against normalized `destinationNumber` when `loopProtectionEnabled` is `true` to prevent SMS forwarding loops.
- `MessageFormatter.kt` (46 lines): Formats outgoing forwarded messages (`"Fwd from <sender>:\n<body>"`) and splits oversized messages for Telegram (`TELEGRAM_SAFE_PART_CHARS = 4000`, `TELEGRAM_MAX_PARTS = 4`, returning `TelegramSplitResult.Parts` or `ExceedsBound`).
- `CountryCatalog.kt` (55 lines): Defines `CountryOption` and a static catalog of 26 countries (India `+91` default) with lookup helpers and calling code regex validation (`^[1-9]\d{0,3}$`).
- `PinCooldownPolicy.kt` (86 lines): Defines `PinAttemptState` and pure monotonic cooldown logic (`FREE_ATTEMPTS_BEFORE_LOCKOUT = 4`, escalating 30s → 60s → 120s → 300s → 600s, preserving cooldown across device reboots using `BOOT_COUNT`).

### `engine/` — Forwarding Orchestration
- `SmsForwardEngine.kt` (102 lines): Coordinates incoming SMS forwarding (`handleIncoming`) within the 8-second broadcast deadline (validation → loop protection → formatting → SMS send → Telegram send → status recording), and executes synthetic test sends (`sendTestSms`, `sendTestTelegram`).

### `receiver/` — Incoming SMS Entry Point
- `SmsReceiver.kt` (59 lines): Manifest-registered `BroadcastReceiver` (protected by `android.permission.BROADCAST_SMS`) listening for `android.provider.Telephony.SMS_RECEIVED`. Concatenates multi-part PDUs, captures `SystemClock.elapsedRealtime()`, invokes `goAsync()`, and hands off to `SmsForwardApp.dispatchIncomingSms()`.

### `security/` — Cryptography & App Lock
- `KeystoreCrypto.kt` (100 lines): Wraps `AndroidKeyStore` to manage a 256-bit AES-GCM key (`sms_forward_aes_v1`) and a 256-bit HMAC-SHA256 key (`sms_forward_hmac_v1`). Provides `encrypt()` (1-byte IV length + 12-byte IV + ciphertext/tag), `decrypt()`, `computeHmac()`, and `deleteKeys()`.
- `PinManager.kt` (240 lines): Manages the optional 6-digit App PIN (`PBKDF2WithHmacSHA256`, 120k iterations, 16-byte random salt, HMAC-SHA256 verifier stored in `pin_verifier.enc`, lockout state stored in `pin_state.enc` via atomic file writes). Defines `PinVerifyResult`.

### `storage/` — Local Persistence
- `AtomicFileHelper.kt`: Shared atomic temp-file write helper (`fsync` + `ATOMIC_MOVE`) used by `SecureSettingsStore` and `PinManager`.
- `SecureSettingsStore.kt`: Thread-safe (`ReentrantReadWriteLock`) encrypted JSON storage (`config.enc`) for `SettingsSnapshot` using `KeystoreCrypto` and `AtomicFileHelper`.
- `StatusStore.kt` (57 lines): Stores strictly generic delivery status strings with `HH:mm` timestamps in `SharedPreferences` (`generic_status_prefs`) and exposes change-listener registration for live UI updates.

### `transport/` — Delivery Channels
- `SmsRouteSender.kt` (153 lines): Queries active SIMs via `SubscriptionManager`, validates permissions (`SEND_SMS`, `READ_PHONE_STATE`) and active SIM/slot integrity (fail-closed), divides multi-part SMS via `SmsManager.divideMessage()`, creates `FLAG_IMMUTABLE or FLAG_ONE_SHOT` `PendingIntent`s, registers attempts with `SmsSentReceiver`, and sends SMS.
- `SmsSentReceiver.kt` (62 lines): Internal non-exported `BroadcastReceiver` tracking per-part carrier callbacks in a bounded in-memory `LinkedHashMap` (max 32 entries) and recording final carrier acceptance or error to `StatusStore`.
- `TelegramSender.kt` (116 lines): Splits text via `MessageFormatter.splitForTelegram()` and sends sequential `POST` requests to `https://api.telegram.org/bot<token>/sendMessage` using `HttpsURLConnection` with dynamic deadline-aware connect/read timeouts, `instanceFollowRedirects = false`, and explicit HTTP/API error mapping.

### `ui/` — User Interface
- `MainActivity.kt` (1,404 lines): Single-activity controller managing `FLAG_SECURE`, edge-to-edge window insets, session routing (Welcome / App Lock / Home), back navigation, all 10 screens, custom PIN keypads, dialogs, permission requests, and live status updates.

---

## 4. Resources (`app/src/main/res/`)

### Layouts (`res/layout/`) — 11 XML files
- `activity_main.xml`: Root `LinearLayout` with a `FrameLayout` containing `<include>` tags for all 10 screens, plus a divider and `BottomNavigationView`.
- `screen_welcome.xml`: Onboarding hero, 3 feature cards, brief privacy line, and "Get Started →" button.
- `screen_app_lock.xml`: Dark blue gradient PIN entry screen with 6 dots, custom 3×4 keypad, error text, and "Forgot PIN? Reset App".
- `screen_home.xml`: Master forwarding switch, service switches (SMS, Telegram, Loop Protection), target summary rows, live status card, and info banner.
- `screen_setup.xml`: Target navigation rows, SIM 1 / SIM 2 selector, Loop Protection toggle, and Country Code picker row.
- `screen_forward_to_sms.xml`: SMS enable toggle, country code pill, phone number input + save button, validation error text, SIM selector, and "Test SMS" button.
- `screen_telegram_forwarding.xml`: Telegram enable toggle, masked bot token input + clear button, group chat ID input + save button, "Test Connection" button, and status banner.
- `screen_settings.xml`: App Lock status/action row, Permissions row, Dark/Light Mode switch, App Information row, and privacy banner.
- `screen_create_change_pin.xml`: Dual 6-dot PIN entry ("Enter New PIN" + "Confirm New PIN"), light-themed custom keypad, mismatch error text, and "Save PIN" button.
- `screen_permissions.xml`: Live status badges for 4 permissions (`RECEIVE_SMS`, `SEND_SMS`, `READ_PHONE_STATE`, `INTERNET`) and buttons to request missing permissions or open Android App Settings.
- `screen_app_information.xml`: App branding, package name, version, build code, and static metadata rows.

### Other Resource Folders
- `res/menu/bottom_nav_menu.xml`: 3-tab bottom navigation (`Home`, `Setup`, `Settings`).
- `res/values/` & `res/values-night/`: Theme (`Theme.SmsForward` based on `Theme.Material3.DayNight.NoActionBar`), keypad/card styles, light & dark color palettes, and `strings.xml` (note: `privacy_notice_body` is defined here but currently unused).
- `res/xml/`: `network_security_config.xml` (blocks cleartext, system CAs only), `backup_rules.xml` & `data_extraction_rules.xml` (exclude all files, prefs, databases, root from backup/transfer).
- `res/drawable/` & `res/color/` & `res/mipmap-anydpi-v26/`: 36 vector icons, shape drawables, PIN dots, keypad circles, banners, bottom nav color selector, and adaptive launcher icon.

---

## 5. Unit Tests (`app/src/test/java/sms/forward/ask/domain/`)

Total test classes: **6 files** (17 unit tests total):
- `CountryCatalogTest.kt` (2 tests)
- `LoopProtectionTest.kt` (2 tests)
- `MessageFormatterTest.kt` (3 tests)
- `PhoneNormalizerTest.kt` (5 tests)
- `PinCooldownPolicyTest.kt` (2 tests)
- `SettingsValidatorTest.kt` (3 tests)

> No `androidTest/` instrumented test suite exists.
