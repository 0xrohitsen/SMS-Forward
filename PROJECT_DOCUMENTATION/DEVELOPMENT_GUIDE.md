# Development Guide — SMS Forward

## 1. Prerequisites & Environment

- **JDK**: Java 17 (`sourceCompatibility = JavaVersion.VERSION_17`, `targetCompatibility = JavaVersion.VERSION_17`, `kotlinOptions.jvmTarget = "17"`).
- **Android SDK**:
  - `compileSdk = 35` (Android 15)
  - `targetSdk = 35`
  - `minSdk = 34` (Android 14)
- **Gradle**: Uses bundled Gradle Wrapper (`./gradlew`, configured for Gradle `9.7.1`, AGP `8.9.1`, Kotlin `2.0.0`).
- **SDK Path**: Configured in `local.properties` (`sdk.dir=...`).

---

## 2. Project Configuration & Signing

### Signing Configuration (`app/build.gradle.kts`)
Release builds look up signing properties in `keystore.properties` at the project root **or** fallback environment variables:

| `keystore.properties` Key | Environment Variable Fallback | Purpose |
| :--- | :--- | :--- |
| `storeFile` | `SIGNING_STORE_FILE` | Path to `.jks` keystore relative to root |
| `storePassword` | `SIGNING_STORE_PASSWORD` | Keystore password |
| `keyAlias` | `SIGNING_KEY_ALIAS` | Key alias inside keystore |
| `keyPassword` | `SIGNING_KEY_PASSWORD` | Key password |

> **Security Warning**: Never print, log, or commit `keystore.properties` or `release-signing.jks`. Ensure a `.gitignore` excludes them before using Git.

---

## 3. Common Commands

Run all commands from the repository root (`/home/askrohit/My Computer/App-Project/SMS-Forward`).

### Run Unit Tests
```bash
./gradlew testDebugUnitTest --console=plain
```
- Runs all 15 JVM unit tests in `app/src/test/java/sms/forward/ask/domain/`.
- HTML report: `app/build/reports/tests/testDebugUnitTest/index.html`
- XML results: `app/build/test-results/testDebugUnitTest/`

### Build Debug APK
```bash
./gradlew assembleDebug
```
- Output: `app/build/outputs/apk/debug/app-debug.apk` (`isDebuggable = true`, `isMinifyEnabled = false`).

### Build Release APK
```bash
./gradlew assembleRelease
```
- Output: `app/build/outputs/apk/release/SMS-Forward-v1.0.0.apk` (`isMinifyEnabled = true`, `isShrinkResources = true`, signed with `release` signing config).

### Run Android Lint
```bash
./gradlew lintDebug
```

---

## 4. Installing & Testing on an Android Device / Emulator

Because `minSdk = 34`, use a physical device or Android Emulator running **Android 14 (API 34)** or **Android 15 (API 35)** with telephony support.

### Install via ADB
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Android 14 / 15 Sideloaded APK Permission Note
When installing via APK outside Google Play ("sideloading"), Android 14/15 restricts sensitive permissions like `RECEIVE_SMS` and `SEND_SMS` by default:
1. Open **Settings → Apps → SMS Forward** (or tap **"Open App Permissions"** in the app).
2. Tap the **⋮ (overflow menu)** in the top-right corner of App Info.
3. Select **"Allow restricted settings"**.
4. Return to **Permissions** and grant **SMS** and **Phone**.

### Testing Incoming SMS on Emulator
On an Android Emulator, simulate an incoming SMS via `adb emu sms send`:
```bash
adb emu sms send +919000000001 "Test OTP 123456 from bank"
```
Verify:
- If `masterEnabled` is on and SMS/Telegram routes are configured, `SmsReceiver` triggers within 8 seconds and `StatusStore` updates `tvHomeLatestStatus` on `HOME`.
- If `loopProtectionEnabled` is on and the sender matches `destinationNumber` (normalized to E.164), forwarding is suppressed.

---

## 5. Conventions & Build Rules

- **No-Log Rule in Release**: `app/proguard-rules.pro` strips `android.util.Log` calls in release builds, and the codebase avoids logging sensitive SMS/token/PIN data altogether.
- **No Unnecessary Dependencies**: The app intentionally avoids third-party libraries (only `core-ktx`, `appcompat`, `material`, and `junit`/`org.json` for tests) to stay lightweight and auditable.
- **No Cleartext Traffic**: Any future network endpoint must use HTTPS (`usesCleartextTraffic="false"`).
