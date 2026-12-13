# SMS Forward

A lightweight, privacy-focused, event-driven Android application (`sms.forward.ask`) that automatically forwards incoming SMS messages to another phone number via **SMS** and/or to a **Telegram** group in real time—without running a permanent foreground service or storing any SMS history.

[![Android 14+](https://img.shields.io/badge/Android-14%2B%20(API%2034--35)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

---

## Features

- **Dual-Channel Forwarding**:
  - **SMS-to-SMS**: Forward incoming SMS from any SIM to a destination phone number using a selected outgoing SIM (`SIM 1` or `SIM 2`), with fail-closed SIM/subscription validation.
  - **SMS-to-Telegram**: Forward incoming SMS directly to a Telegram group/chat over HTTPS (`api.telegram.org`) with automatic chunking (up to 4 × 4,000 chars).
- **Event-Driven Architecture**: Uses Android's `SMS_RECEIVED` `BroadcastReceiver` (`goAsync()`) with a bounded worker pool and an 8-second execution deadline—no permanent foreground service.
- **Loop Protection**: Automatically suppresses echoes when an incoming phone number matches your configured E.164 SMS destination.
- **Privacy & Security First**:
  - **Zero SMS history stored**: Only generic status summaries (e.g., `SMS accepted by carrier`, `Telegram sent`) with `HH:mm` timestamps are kept.
  - **Encrypted local config**: Settings, BotFather token, and PIN verifier/cooldown state are encrypted at rest using **Android Keystore** (`AES-256-GCM` + `HMAC-SHA256`).
  - **Optional 6-Digit App Lock**: PBKDF2-HMAC-SHA256 (120,000 iterations) with monotonic `elapsedRealtime()` + `BOOT_COUNT` brute-force cooldowns.
  - **OS Hardening**: `FLAG_SECURE` screen-capture protection, `allowBackup="false"`, and `usesCleartextTraffic="false"`.
- **Material 3 UI**: Clean Light & Dark mode interface with guided **Configure → Test → Enable** route setup.

---

## Download & Install (Release APK)

Download the signed release APK (`SMS-Forward-v1.0.0.apk`) from the [GitHub Releases](https://github.com/0xrohitsen/SMS-Forward/releases) page.

### Android 14 / 15 Sideloading Setup
1. Install `SMS-Forward-v1.0.0.apk` on your Android **14+** device.
2. Open **Phone Settings → Apps → SMS Forward → `⋮` (top-right) → Allow restricted settings**, then grant **SMS** and **Phone** permissions.
3. Open **App battery usage → Unrestricted** so background and post-reboot SMS forwarding runs reliably.

> **Disclaimer**: SMS and Telegram groups are not end-to-end encrypted. Mobile carriers and Telegram may retain messages, and all members of your target Telegram group can read forwarded texts. Only use this app on devices and messages you own and are authorized to access.

---

## Build From Source

### Prerequisites
- JDK 17
- Android SDK (`compileSdk 35`, `minSdk 34`, `targetSdk 35`)
- Local `sdk.dir` configured in `local.properties`

### Commands
```bash
# Run JVM unit tests
./gradlew testDebugUnitTest --console=plain

# Build debug APK
./gradlew assembleDebug

# Build signed release APK (provide signing env vars or keystore.properties)
export SIGNING_STORE_FILE=/path/to/keystore.jks
export SIGNING_STORE_PASSWORD=...
export SIGNING_KEY_ALIAS=...
export SIGNING_KEY_PASSWORD=...
./gradlew assembleRelease
```

---

## Documentation

Full architectural, security, database/storage, API, and UX documentation is available in [`PROJECT_DOCUMENTATION/`](PROJECT_DOCUMENTATION/MASTER_PROJECT_CONTEXT.md):
- [Project Overview](PROJECT_DOCUMENTATION/PROJECT_OVERVIEW.md)
- [Project Structure](PROJECT_DOCUMENTATION/PROJECT_STRUCTURE.md)
- [Feature Inventory](PROJECT_DOCUMENTATION/FEATURE_INVENTORY.md)
- [Storage Architecture](PROJECT_DOCUMENTATION/DATABASE_ARCHITECTURE.md)
- [API & Platform Integration](PROJECT_DOCUMENTATION/API_DOCUMENTATION.md)
- [User Workflows](PROJECT_DOCUMENTATION/USER_WORKFLOWS.md)
- [App Flow & Mind Map](PROJECT_DOCUMENTATION/APP_FLOW_MINDMAP.md)
- [Security Audit](PROJECT_DOCUMENTATION/SECURITY_AUDIT.md)
- [Codebase Health](PROJECT_DOCUMENTATION/CODEBASE_HEALTH.md)
- [Development Guide](PROJECT_DOCUMENTATION/DEVELOPMENT_GUIDE.md)

---

## License

Released under the [MIT License](LICENSE).
