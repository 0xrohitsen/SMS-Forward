<div align="center">

# SMS Forward

**Automatic, Privacy-First Android SMS & OTP Forwarder (Dual-SIM SMS + Telegram)**

Forward incoming SMS and bank OTPs automatically in real time to another mobile number or a Telegram group—with **no background battery-draining service**, **zero SMS history stored**, and **Android Keystore encryption**.

<p>
  <a href="https://github.com/0xrohitsen/SMS-Forward/releases/download/v1.0.0/SMS-Forward-v1.0.0.apk">
    <img src="https://img.shields.io/badge/Download_APK-v1.0.0_(2.2_MB)-1677FF?style=for-the-badge&logo=android&logoColor=white" alt="Download SMS Forward APK v1.0.0" />
  </a>
  <a href="https://github.com/0xrohitsen/SMS-Forward/releases/latest">
    <img src="https://img.shields.io/badge/All_Releases-GitHub-0F172A?style=for-the-badge&logo=github&logoColor=white" alt="Latest Release" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-14%2B%20(API%2034--35)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 14+" />
  <img src="https://img.shields.io/badge/Kotlin-2.0.0-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0.0" />
  <img src="https://img.shields.io/badge/Material_3-Light_%26_Dark-1677FF?style=flat-square" alt="Material 3" />
  <img src="https://img.shields.io/badge/Zero_SMS_Storage-Privacy_First-16A34A?style=flat-square" alt="Privacy First" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="MIT License" /></a>
</p>

[Download APK](#-download--easy-setup) • [Screenshots](#-screenshots) • [Key Highlights](#-key-highlights) • [How It Works](#-how-it-works) • [Telegram Setup](#-telegram-group-setup) • [Security](#-security--privacy-architecture)

</div>

---

## Screenshots

<div align="center">

<table>
  <tr>
    <td align="center"><strong>Home Dashboard</strong></td>
    <td align="center"><strong>Setup Hub</strong></td>
    <td align="center"><strong>Forward to SMS</strong></td>
    <td align="center"><strong>Telegram Setup</strong></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/02_home.png" width="195" alt="SMS Forward Home Dashboard" /></td>
    <td><img src="docs/screenshots/03_setup.png" width="195" alt="SMS Forward Setup Hub" /></td>
    <td><img src="docs/screenshots/04_forward_sms.png" width="195" alt="Forward to SMS Screen" /></td>
    <td><img src="docs/screenshots/05_telegram.png" width="195" alt="Telegram Forwarding Screen" /></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center"><strong>Welcome &amp; Privacy Notice</strong></td>
    <td align="center"><strong>Settings &amp; Theme</strong></td>
    <td align="center"><strong>6-Digit App Lock</strong></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/01_welcome.png" width="195" alt="Welcome Screen" /></td>
    <td><img src="docs/screenshots/06_settings.png" width="195" alt="Settings Screen" /></td>
    <td><img src="docs/screenshots/07_app_lock.png" width="195" alt="6-Digit App Lock Screen" /></td>
  </tr>
</table>

<sub>UI previews rendered from the app layouts using sample placeholder numbers (`+919000000002`, `-1001234567890`). Live device screenshots are blocked by `FLAG_SECURE` for your privacy.</sub>

</div>

---

## Key Highlights

- **Works Independently of Google Messages**: You do **not** need to change your default SMS app. **SMS Forward** reads `SMS_RECEIVED` directly from Android's Telephony system, so bank OTPs and service SMS still forward even if Google Messages moves them to Spam.
- **Forward to Phone & Telegram Together**: Route incoming SMS from both SIMs to another phone number (via SIM 1 or SIM 2), a Telegram group, or both simultaneously.
- **No Battery-Draining Background Service**: Wakes up instantly only when an SMS arrives, forwards within **8 seconds**, and sleeps right after.
- **Works Automatically After Reboot**: Once you unlock your phone lockscreen once after restarting, forwarding resumes automatically without opening the app.
- **Zero Message History Stored**: Never saves your SMS bodies, OTPs, or sender numbers on disk. Home only displays generic status lines (`SMS accepted by carrier`, `Telegram sent`) with timestamps.
- **Loop Protection**: Automatically stops infinite SMS loops when an incoming phone number matches your configured SMS destination.
- **6-Digit PIN Lock + Screenshot Protection**: Optional PBKDF2-HMAC-SHA256 PIN lock with tamper-resistant cooldowns (`30s → 600s`) and `FLAG_SECURE` enabled across the app.

---

## Download & Easy Setup

<div align="center">

<a href="https://github.com/0xrohitsen/SMS-Forward/releases/download/v1.0.0/SMS-Forward-v1.0.0.apk">
  <img src="https://img.shields.io/badge/Download_SMS--Forward--v1.0.0.apk-Android_14%2B-1677FF?style=for-the-badge&logo=android&logoColor=white" alt="Download SMS Forward APK" />
</a>

</div>

### 3 Simple Steps on Your Phone
1. **Download & Install**: Tap the **Download APK** button above (`SMS-Forward-v1.0.0.apk`, `2.2 MB`) and install it on your Android **14** or **15+** phone.
2. **Allow Restricted Settings (Android 14/15)**:
   - Open **Phone Settings → Apps → SMS Forward → `⋮` (top-right) → Allow restricted settings**.
   - Grant **SMS** and **Phone** permissions.
3. **Keep Background Delivery Reliable**:
   - Open **Phone Settings → Apps → SMS Forward → App battery usage → Unrestricted** (and enable *Autostart* on Xiaomi, Oppo, Vivo, Realme, or OnePlus phones).

---

## How It Works

```text
Incoming SMS (SIM 1 or SIM 2)
   │  OS Broadcast: android.provider.Telephony.SMS_RECEIVED
   ▼
SmsReceiver (goAsync, 8-second deadline)
   │
   ├──► LoopProtection (suppresses echoes from your SMS destination)
   │
   ├──► SMS Route ──────► SmsManager (chosen SIM 1/2) ──► Carrier Delivery Status
   │
   └──► Telegram Route ─► HTTPS POST api.telegram.org/bot.../sendMessage
```

1. Open **Setup** → pick **Forward To (SMS)** or **Telegram Forwarding**.
2. Follow the guided **1. Configure → 2. Test → 3. Enable** flow.
3. Turn on **Forwarding Active** on **Home**—done!

---

## Telegram Group Setup

1. Open [@BotFather](https://t.me/BotFather) on Telegram, run `/newbot`, and copy your bot token.
2. Create a private Telegram group, add your new bot to the group, and get the numeric group chat ID (usually starts with `-100...`).
3. Open **SMS Forward → Setup → Telegram Forwarding**, paste the **Bot Token** and **Chat ID**, tap **Test Connection**, and turn the switch ON.

> **Privacy Notice**: SMS and standard Telegram groups are **not** end-to-end encrypted. Mobile carriers and Telegram may retain messages, and all members of your target Telegram group can read forwarded texts. Only use this app on devices and messages you own and are authorized to access.

---

## Security & Privacy Architecture

| Security Layer | Implementation |
| :--- | :--- |
| **At-Rest Encryption** | Android Keystore `AES/GCM/NoPadding` (256-bit, 12-byte random IV) for `config.enc`, `pin_verifier.enc`, and `pin_state.enc` with atomic file writes. |
| **PIN Cryptography** | `PBKDF2WithHmacSHA256` (`120,000` iterations, 16-byte `SecureRandom` salt) + Keystore `HmacSHA256` tag verified in constant time (`MessageDigest.isEqual`). |
| **Tamper-Resistant Lockout** | Uses monotonic `SystemClock.elapsedRealtime()` + `Settings.Global.BOOT_COUNT` so changing the device clock cannot bypass lockouts. |
| **OS & Network Hardening** | `FLAG_SECURE` (blocks screenshots & recents previews), `allowBackup="false"`, `usesCleartextTraffic="false"`, `BROADCAST_SMS` receiver guard, and `IME_FLAG_NO_PERSONALIZED_LEARNING`. |
| **Zero Trackers** | Zero analytics, ad SDKs, or cloud backends—only `androidx.core`, `androidx.appcompat`, and `material`. |

---

## Build From Source

### Prerequisites
- **JDK 17**
- **Android SDK** (`compileSdk 35`, `minSdk 34`, `targetSdk 35`)
- `local.properties` containing `sdk.dir=/path/to/Android/Sdk`

```bash
# Run JVM unit tests (17 tests across 6 domain test suites)
./gradlew testDebugUnitTest --console=plain

# Build debug APK
./gradlew assembleDebug

# Build signed release APK (using signing env vars or keystore.properties)
export SIGNING_STORE_FILE=/path/to/release-signing.jks
export SIGNING_STORE_PASSWORD=your_store_password
export SIGNING_KEY_ALIAS=your_key_alias
export SIGNING_KEY_PASSWORD=your_key_password
./gradlew assembleRelease
```

---

## Project Documentation

Full technical documentation is available in [`PROJECT_DOCUMENTATION/`](PROJECT_DOCUMENTATION/MASTER_PROJECT_CONTEXT.md):

- [Master Project Context](PROJECT_DOCUMENTATION/MASTER_PROJECT_CONTEXT.md) • [Project Overview](PROJECT_DOCUMENTATION/PROJECT_OVERVIEW.md) • [Project Structure](PROJECT_DOCUMENTATION/PROJECT_STRUCTURE.md)
- [Feature Inventory](PROJECT_DOCUMENTATION/FEATURE_INVENTORY.md) • [Storage Architecture](PROJECT_DOCUMENTATION/DATABASE_ARCHITECTURE.md) • [API & Platform Integration](PROJECT_DOCUMENTATION/API_DOCUMENTATION.md)
- [User Workflows](PROJECT_DOCUMENTATION/USER_WORKFLOWS.md) • [App Flow & Mind Map](PROJECT_DOCUMENTATION/APP_FLOW_MINDMAP.md)
- [Security Audit](PROJECT_DOCUMENTATION/SECURITY_AUDIT.md) • [Codebase Health](PROJECT_DOCUMENTATION/CODEBASE_HEALTH.md) • [Development Guide](PROJECT_DOCUMENTATION/DEVELOPMENT_GUIDE.md)

---

## License

Released under the [MIT License](LICENSE) © 2026 Rohit Sen.
