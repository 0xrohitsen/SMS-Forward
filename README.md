<div align="center">

# SMS Forward

**Automatic, Privacy-First Android SMS & OTP Forwarder (SMS + Telegram)**

Forward incoming SMS and OTPs in real time from Dual-SIM Android 14/15 phones to another mobile number or a Telegram group—with **no background foreground service**, **zero SMS history stored**, and **Android Keystore encryption**.

<p>
  <a href="https://github.com/0xrohitsen/SMS-Forward/releases/download/v1.0.0/SMS-Forward-v1.0.0.apk">
    <img src="https://img.shields.io/badge/Download_APK-v1.0.0_(2.2_MB)-1677FF?style=for-the-badge&logo=android&logoColor=white" alt="Download SMS Forward APK v1.0.0" />
  </a>
  <a href="https://github.com/0xrohitsen/SMS-Forward/releases/latest">
    <img src="https://img.shields.io/badge/GitHub_Releases-Latest-0F172A?style=for-the-badge&logo=github&logoColor=white" alt="Latest Release" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-14%2B%20(API%2034--35)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 14+" />
  <img src="https://img.shields.io/badge/Kotlin-2.0.0-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0.0" />
  <img src="https://img.shields.io/badge/Material_3-Light_%26_Dark-1677FF?style=flat-square" alt="Material 3" />
  <img src="https://img.shields.io/badge/Zero_SMS_Storage-Privacy_First-16A34A?style=flat-square" alt="Privacy First" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="MIT License" /></a>
</p>

[Download APK](#-download--install) • [Key Features](#-key-features) • [How It Works](#-how-it-works) • [Telegram Setup](#-telegram-group-setup) • [Security](#-security--privacy-architecture) • [Build From Source](#-build-from-source)

</div>

---

## Why SMS Forward?

Most SMS forwarder apps run heavy background services, require setting the app as your default SMS handler, or store sensitive messages in unencrypted storage. **SMS Forward** (`sms.forward.ask`) is built cleanly for personal Android 14+ devices:

- **Works Alongside Google Messages**: Does **not** need to be your default SMS app—intercepts `SMS_RECEIVED` directly from the Android Telephony stack (even when Google Messages moves messages to Spam).
- **No Permanent Foreground Service**: Event-driven wake-up on incoming SMS with a strict **8-second execution budget**—zero constant battery drain or persistent notification clutter.
- **Zero Message History Stored**: Never saves incoming SMS bodies, OTPs, or sender numbers on disk. Only generic status summaries (`SMS accepted by carrier`, `Telegram sent`) with `HH:mm` timestamps are shown.
- **Encrypted Everything**: Bot tokens, phone numbers, and PIN credentials are encrypted locally with **Android Keystore (`AES-256-GCM`)**.

---

## Key Features

| Feature | Description |
| :--- | :--- |
| **SMS-to-SMS Forwarding** | Forward all incoming SMS from either SIM to a target E.164 phone number using your selected outgoing slot (`SIM 1` or `SIM 2`). |
| **Fail-Closed Dual-SIM Guard** | Validates both the SIM slot and `subscriptionId` before sending so swapped or removed SIMs never trigger accidental charges. |
| **Telegram Group Forwarding** | Delivers SMS as plain text via Telegram Bot API (`https://api.telegram.org`) with automatic safe splitting (up to `4 × 4,000` chars). |
| **Loop Protection** | Normalizes incoming phone numbers to E.164 and automatically suppresses echoes matching your configured SMS destination. |
| **Optional 6-Digit App Lock** | PBKDF2-HMAC-SHA256 (`120,000` iterations) + Keystore `HMAC-SHA256`, monotonic cooldown (`30s → 600s`), and auto-lock on screen-off or backgrounding. |
| **Country Dialing & Alphanumeric IDs** | Supports 26 countries with ISO-aware dialing (`US +1` vs `CA +1`) while preserving bank/service alphanumeric sender IDs (e.g., `AD-HDFCBK`). |
| **Built-in Route Testing** | Send synthetic test messages (containing zero real SMS data) to verify SMS and Telegram delivery before turning Master Forwarding on. |

---

## Download & Install

<a href="https://github.com/0xrohitsen/SMS-Forward/releases/download/v1.0.0/SMS-Forward-v1.0.0.apk">
  <img src="https://img.shields.io/badge/Download_SMS--Forward--v1.0.0.apk-Release_Build-1677FF?style=for-the-badge&logo=android&logoColor=white" alt="Download SMS Forward APK" />
</a>

### Android 14 / 15 Sideloading Setup (3 Steps)

1. **Install the APK**: Download `SMS-Forward-v1.0.0.apk` from [Releases](https://github.com/0xrohitsen/SMS-Forward/releases/latest) and install it on an Android **14+** device.
2. **Allow Restricted Settings** *(required by Android 14/15 for sideloaded SMS apps)*:
   - Open **Phone Settings → Apps → SMS Forward → `⋮` (top-right) → Allow restricted settings**.
   - Grant **SMS** and **Phone** permissions.
3. **Set Battery to Unrestricted**:
   - Open **Phone Settings → Apps → SMS Forward → App battery usage → Unrestricted** (and enable *Autostart* on Xiaomi/Oppo/Vivo/Realme/OnePlus devices) so forwarding stays reliable in the background and after device reboots.

---

## How It Works

```text
Incoming SMS (SIM 1 or SIM 2)
   │  OS Broadcast: android.provider.Telephony.SMS_RECEIVED
   ▼
SmsReceiver (goAsync, 8-second deadline)
   │
   ├──► LoopProtection (suppress if sender E.164 == SMS destination)
   │
   ├──► SMS Route ──────► SmsManager (selected SIM) ──► Carrier Delivery Status
   │
   └──► Telegram Route ─► HTTPS POST api.telegram.org/bot.../sendMessage
```

1. **Configure → Test → Enable**: Add your SMS destination or Telegram Bot credentials, tap **Test** to verify delivery, and enable **Master Forwarding** on Home.
2. **Post-Reboot Behavior**: After rebooting your phone, unlock your lockscreen **once**—Android automatically wakes **SMS Forward** whenever an SMS arrives without requiring you to reopen the app.

---

## Telegram Group Setup

1. Open [@BotFather](https://t.me/BotFather) on Telegram, run `/newbot`, and copy the bot token.
2. Create a private Telegram group, add your new bot to the group, and find the numeric group chat ID (typically starts with `-100...`).
3. In **SMS Forward → Setup → Telegram Forwarding**, paste the **Bot Token** and **Chat ID**, tap **Test Connection**, and enable the route.

> **Privacy Notice**: SMS and standard Telegram groups are **not** end-to-end encrypted. Mobile carriers and Telegram may retain messages, and all members of your target Telegram group can read forwarded texts. Only use this app on devices and messages you own and are authorized to access.

---

## Security & Privacy Architecture

| Layer | Implementation |
| :--- | :--- |
| **At-Rest Encryption** | Android Keystore `AES/GCM/NoPadding` (256-bit, 12-byte random IV) for `config.enc`, `pin_verifier.enc`, and `pin_state.enc` with atomic file writes. |
| **PIN Cryptography** | `PBKDF2WithHmacSHA256` (`120,000` iterations, 16-byte `SecureRandom` salt) + Keystore `HmacSHA256` tag verified in constant time (`MessageDigest.isEqual`). |
| **Tamper-Resistant Lockout** | Uses monotonic `SystemClock.elapsedRealtime()` + `Settings.Global.BOOT_COUNT` so device clock changes cannot bypass cooldowns. |
| **OS & Network Hardening** | `FLAG_SECURE` (blocks screenshots/recents previews), `allowBackup="false"`, `usesCleartextTraffic="false"`, `BROADCAST_SMS` receiver guard, and `IME_FLAG_NO_PERSONALIZED_LEARNING`. |
| **No Third-Party Trackers** | Zero analytics, crash SDKs, or ad libraries—only `androidx.core`, `androidx.appcompat`, and `material`. |

---

## Build From Source

### Prerequisites
- **JDK 17**
- **Android SDK** (`compileSdk 35`, `minSdk 34`, `targetSdk 35`)
- `local.properties` containing `sdk.dir=/path/to/Android/Sdk`

### Gradle Commands
```bash
# Run JVM unit tests (17 tests across 6 domain test suites)
./gradlew testDebugUnitTest --console=plain

# Build debug APK
./gradlew assembleDebug

# Build signed release APK (using environment variables or keystore.properties)
export SIGNING_STORE_FILE=/path/to/release-signing.jks
export SIGNING_STORE_PASSWORD=your_store_password
export SIGNING_KEY_ALIAS=your_key_alias
export SIGNING_KEY_PASSWORD=your_key_password
./gradlew assembleRelease
```

---

## Project Documentation

Comprehensive technical documentation lives in [`PROJECT_DOCUMENTATION/`](PROJECT_DOCUMENTATION/MASTER_PROJECT_CONTEXT.md):

- [Master Project Context](PROJECT_DOCUMENTATION/MASTER_PROJECT_CONTEXT.md) • [Project Overview](PROJECT_DOCUMENTATION/PROJECT_OVERVIEW.md) • [Project Structure](PROJECT_DOCUMENTATION/PROJECT_STRUCTURE.md)
- [Feature Inventory](PROJECT_DOCUMENTATION/FEATURE_INVENTORY.md) • [Storage Architecture](PROJECT_DOCUMENTATION/DATABASE_ARCHITECTURE.md) • [API & Platform Integration](PROJECT_DOCUMENTATION/API_DOCUMENTATION.md)
- [User Workflows](PROJECT_DOCUMENTATION/USER_WORKFLOWS.md) • [App Flow & Mind Map](PROJECT_DOCUMENTATION/APP_FLOW_MINDMAP.md)
- [Security Audit](PROJECT_DOCUMENTATION/SECURITY_AUDIT.md) • [Codebase Health](PROJECT_DOCUMENTATION/CODEBASE_HEALTH.md) • [Development Guide](PROJECT_DOCUMENTATION/DEVELOPMENT_GUIDE.md)

---

## License

Released under the [MIT License](LICENSE) © 2026 Rohit Sen.
