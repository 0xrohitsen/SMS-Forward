# Project Overview — SMS Forward

## 1. Application Purpose

**SMS Forward** (`sms.forward.ask`, v1.0.0) is a lightweight, personal-use, event-driven Android application that automatically forwards incoming SMS messages received on any SIM card to one or both of the following destinations:

1. **Another Phone Number (via SMS)**: Using Android's `SmsManager` on a user-selected outgoing SIM slot (SIM 1 or SIM 2).
2. **A Telegram Group / Chat**: Using the Telegram Bot API (`POST https://api.telegram.org/bot<token>/sendMessage`).

### Why It Was Built
- Designed for personal/dual-SIM scenarios where a user wants incoming SMS (including OTPs and bank alerts) forwarded automatically without running a persistent foreground service ("no permanent service" / event-driven architecture).
- Built with a privacy-first local storage model: **no incoming SMS history or message bodies are stored on disk**, and configuration/credentials are encrypted locally using Android Keystore.

### Target Users
- Single device owners / personal users on **Android 14 (API 34)** and **Android 15 (API 35)** who own and are authorized to access the device's incoming SMS (explicitly noted in `strings.xml` and `screen_app_information.xml`: Distribution = "Personal use").
- There are **no user accounts, multi-tenancy, admin roles, or payment systems**.

---

## 2. High-Level Architecture

The application is a **purely client-side, single-module native Android app** with zero custom backend servers, zero cloud databases, and zero background foreground services.

```
[Incoming SMS from Carrier / System]
        │  Broadcast: android.provider.Telephony.SMS_RECEIVED
        │  (Requires system permission BROADCAST_SMS)
        ▼
┌───────────────────────────────────────────────────────────┐
│ SmsReceiver (BroadcastReceiver + goAsync())               │
│  - Extracts & concatenates multi-part SMS sender & body   │
│  - Captures SystemClock.elapsedRealtime()                 │
└───────────────────────────┬───────────────────────────────┘
                            │
                            ▼
┌───────────────────────────────────────────────────────────┐
│ SmsForwardApp (Application / Service Locator)             │
│  - Bounded ThreadPoolExecutor (2 threads, queue cap 8)    │
│  - SingleThreadScheduledExecutor for 8,000 ms deadline    │
└───────────────────────────┬───────────────────────────────┘
                            │
                            ▼
┌───────────────────────────────────────────────────────────┐
│ SmsForwardEngine                                          │
│  1. Load & decrypt SettingsSnapshot from config.enc       │
│  2. Check masterEnabled & SettingsValidator               │
│  3. Normalize sender & evaluate LoopProtection            │
│  4. Format text: "Fwd from <sender>:\n<body>"             │
│  5. Dispatch to active routes before 8s deadline:         │
│     ├──► SmsRouteSender ──► SmsManager ──► SmsSentReceiver│
│     └──► TelegramSender ──► HttpsURLConnection (Telegram) │
│  6. Record generic status + HH:mm in StatusStore          │
└───────────────────────────────────────────────────────────┘
```

### Key Architectural Characteristics
- **Event-Driven Broadcast Processing**: Relies on a manifest-registered `BroadcastReceiver` (`SmsReceiver`) with `goAsync()` and an internal `BROADCAST_DEADLINE_MS = 8_000L` (8 seconds) to stay safely below Android's ~10-second `BroadcastReceiver` ANR timeout.
- **No Persistent Message Queue**: Because the app guarantees no SMS content is stored on disk, failed deliveries (e.g., offline, timeout, rate limit) are **not** persisted or retried via `WorkManager`.
- **Single-Activity View-Swapping UI**: `MainActivity` hosts all 10 screens as `<include>` layouts inside a `FrameLayout` in `activity_main.xml`, toggling `View.VISIBLE` / `View.GONE` without Jetpack Navigation or `Fragment`s.
- **Manual Dependency Injection**: `SmsForwardApp` instantiates and holds all singletons (`KeystoreCrypto`, `PinManager`, `SecureSettingsStore`, `StatusStore`, `SessionLockManager`, `SmsRouteSender`, `TelegramSender`, `SmsForwardEngine`).
- **Zero-Backend / Direct-to-API**: Telegram forwarding communicates directly from the device to `https://api.telegram.org` over TLS (`HttpsURLConnection` with `usesCleartextTraffic="false"`).

---

## 3. Technology Stack

| Layer | Technology / Choice | Verified Details |
| :--- | :--- | :--- |
| **Language** | Kotlin | Kotlin `2.0.0` (`jvmTarget = "17"`) |
| **Platform** | Native Android SDK | `compileSdk = 35`, `minSdk = 34`, `targetSdk = 35` |
| **Build System** | Gradle (Kotlin DSL) | Gradle Wrapper `9.7.1`, AGP `8.9.1`, JDK 17 |
| **UI Toolkit** | Android Views + XML + Material 3 | `com.google.android.material:material:1.12.0`, `androidx.appcompat:appcompat:1.7.0`, `androidx.core:core-ktx:1.15.0` |
| **Networking** | `java.net.URL` / `javax.net.ssl.HttpsURLConnection` | Standard JDK HTTPS client (no Retrofit/OkHttp) |
| **JSON** | `org.json.JSONObject` | Built-in Android SDK `org.json` (`org.json:json:20240303` for JVM unit tests) |
| **Cryptography** | Android Keystore + `javax.crypto` | AES-256-GCM (`AES/GCM/NoPadding`), HMAC-SHA256 (`HmacSHA256`), `PBKDF2WithHmacSHA256` (120,000 iterations) |
| **Telephony** | Android Telephony APIs | `Telephony.Sms.Intents`, `SmsManager`, `SubscriptionManager` |
| **Local Storage** | Internal Files + `SharedPreferences` | Encrypted files (`config.enc`, `pin_verifier.enc`, `pin_state.enc`) + unencrypted generic status/theme prefs |
| **Testing** | JUnit 4 | `junit:junit:4.13.2` (15 pure JVM domain unit tests; no instrumented UI tests) |
| **Code Shrinking** | R8 / ProGuard | Enabled in `release` (`isMinifyEnabled = true`, `isShrinkResources = true`) |

---

## 4. Scope Boundaries (What Is NOT in This Project)

Verified absent from the codebase:
- **No Backend Server**: No REST/GraphQL server, no Cloud Functions, no Node/Python/Go backend.
- **No Database Engine**: No SQLite, Room, Realm, Firestore, or PostgreSQL.
- **No Firebase / Analytics / Crashlytics**: Zero Google Play Services or third-party telemetry SDKs.
- **No Payments / Subscriptions / Admin Panel**: Completely free personal utility.
- **No Multi-Rule Filtering Engine**: Forwards *all* incoming SMS (except loop-protected destination echoes); there are no keyword filters, sender allowlists/blocklists, or multiple forwarding destinations in the active UI/engine.
