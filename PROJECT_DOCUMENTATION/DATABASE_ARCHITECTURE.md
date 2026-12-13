# Database & Local Storage Architecture — SMS Forward

## 1. Overview

**SMS Forward has NO SQLite database, NO Room/Realm ORM, and NO remote/cloud database.**

By explicit privacy design ("No incoming SMS history is stored inside this app"), the application never stores SMS message bodies, incoming sender phone numbers, or forwarding logs. All state is stored locally in the app's private internal storage (`context.filesDir` and `shared_prefs/`) using:

1. **Three AES-256-GCM encrypted files** backed by **Android Keystore** (`KeystoreCrypto`) with atomic temp-file replacement.
2. **Two unencrypted `SharedPreferences` files** holding strictly non-sensitive metadata (generic status lines and UI theme mode).
3. **Android Keystore hardware/OS-backed key entries** (`AndroidKeyStore`).

---

## 2. Storage Inventory & Schemas

### A. `config.enc` (Encrypted Application Settings)
- **Manager**: `SecureSettingsStore` (`storage/SecureSettingsStore.kt`)
- **Location**: `<filesDir>/config.enc` (temp file during write: `<filesDir>/config.enc.tmp`)
- **Concurrency**: Protected by `ReentrantReadWriteLock` (`rwLock.read` / `rwLock.write`).
- **Write Atomicity**: `FileOutputStream` → `flush()` → `fd.sync()` → `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`.
- **Encryption**: AES-256-GCM (`KeystoreCrypto.encrypt`) over UTF-8 JSON.
- **Fallback on Missing/Corrupt**: Returns `SettingsSnapshot(masterEnabled = false)` (all defaults).

#### JSON Document Structure (`SettingsSnapshot`)

| JSON Key | Kotlin Type | Default Value | Description |
| :--- | :--- | :--- | :--- |
| `privacyConsentAccepted` | `Boolean` | `false` | Set `true` after Welcome screen "Get Started". |
| `appLockEnabled` | `Boolean` | `false` | Enables 6-digit App PIN lock check on launch/resume. |
| `masterEnabled` | `Boolean` | `false` | Global forwarding kill-switch. |
| `defaultCountryCallingCode` | `String` | `"91"` | Calling code without `+` (e.g., `"91"`, `"1"`, `"44"`). |
| `defaultCountryIso` | `String` | `""` | ISO 3166-1 alpha-2 country code (e.g., `"US"` vs `"CA"` for `+1`). |
| `smsEnabled` | `Boolean` | `false` | Enables SMS-to-SMS forwarding route. |
| `destinationNumber` | `String` | `""` | Single E.164 destination phone number (e.g., `"+91..."`). |
| `selectedSimSlot` | `Int` | `0` | `0` = SIM 1, `1` = SIM 2. |
| `selectedSubscriptionId` | `Int` | `-1` (`INVALID_SUBSCRIPTION_ID`) | Android `SubscriptionInfo.subscriptionId` bound at configuration time. |
| `telegramEnabled` | `Boolean` | `false` | Enables SMS-to-Telegram forwarding route. |
| `telegramBotToken` | `String` | `""` | Telegram BotFather token (`^\d{6,15}:[A-Za-z0-9_-]{25,64}$`). |
| `telegramChatId` | `String` | `""` | Numeric Telegram group/channel/chat ID (`^-?\d{5,20}$`). |
| `loopProtectionEnabled` | `Boolean` | `true` | Suppresses incoming SMS whose E.164 sender matches `destinationNumber`. |

---

### B. `pin_verifier.enc` (Encrypted PIN Verifier)
- **Manager**: `PinManager` (`security/PinManager.kt`)
- **Location**: `<filesDir>/pin_verifier.enc` (temp: `pin_verifier.enc.tmp`)
- **Concurrency**: Synchronized on `PinManager.lock`.
- **Encryption**: AES-256-GCM (`KeystoreCrypto.encrypt`) over UTF-8 JSON.

#### JSON Document Structure

| JSON Key | Type | Value / Constraints | Description |
| :--- | :--- | :--- | :--- |
| `salt` | `String` (Base64 `NO_WRAP`) | 16 random bytes (`SecureRandom`) | Per-PIN random salt. |
| `iterations` | `Int` | `120000` | PBKDF2-HMAC-SHA256 iteration count. |
| `mac` | `String` (Base64 `NO_WRAP`) | 32 bytes | Keystore `HmacSHA256` over `salt (16B) \|\| iterations (4B BE) \|\| pbkdf2_digest (32B)`. |

> **Defense-in-Depth**: Even if an attacker extracts `pin_verifier.enc` and breaks AES-GCM, they only see an HMAC tag produced by the non-exportable `AndroidKeyStore` HMAC key (`sms_forward_hmac_v1`), preventing offline PIN brute-forcing without the device's Keystore.

---

### C. `pin_state.enc` (Encrypted Lockout & Cooldown State)
- **Manager**: `PinManager` (`security/PinManager.kt`) & `PinCooldownPolicy` (`domain/PinCooldownPolicy.kt`)
- **Location**: `<filesDir>/pin_state.enc` (temp: `pin_state.enc.tmp`)
- **Encryption**: AES-256-GCM (`KeystoreCrypto.encrypt`) over UTF-8 JSON.
- **Fallback on Tamper/Corruption**: `loadAttemptState()` returns a conservative penalty state: `failedAttempts = 5`, `cooldownRemainingMs = 30_000L`, `lastElapsedMs = elapsedRealtime()`, `lastBootCount = BOOT_COUNT`.

#### JSON Document Structure (`PinAttemptState`)

| JSON Key | Kotlin Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `failedAttempts` | `Int` | `0` | Consecutive failed PIN attempts. |
| `cooldownRemainingMs` | `Long` | `0L` | Remaining lockout time in milliseconds. |
| `lastElapsedMs` | `Long` | `0L` | `SystemClock.elapsedRealtime()` at last state update. |
| `lastBootCount` | `Int` | `-1` | `Settings.Global.BOOT_COUNT` at last state update. |

---

### D. `generic_status_prefs` (Unencrypted `SharedPreferences`)
- **Manager**: `StatusStore` (`storage/StatusStore.kt`)
- **Location**: `shared_prefs/generic_status_prefs.xml` (`MODE_PRIVATE`)
- **Privacy Rule**: Strictly stores generic outcomes + `HH:mm` timestamp — **no SMS body, sender, destination number, or tokens**.

| Key | Type | Default | Example Values |
| :--- | :--- | :--- | :--- |
| `last_sms_status` | `String` | `"—"` | `"SMS queued (SIM 1) (14:22)"`, `"SMS accepted by carrier (14:22)"`, `"SMS failed: SIM 1 unavailable or changed (14:22)"` |
| `last_telegram_status` | `String` | `"—"` | `"Telegram sent (14:22)"`, `"Telegram failed: HTTP 429 rate limit (14:22)"`, `"Skipped: overload (14:22)"` |

---

### E. `ui_theme_prefs` (Unencrypted `SharedPreferences`)
- **Manager**: `SmsForwardApp` (`SmsForwardApp.kt`)
- **Location**: `shared_prefs/ui_theme_prefs.xml` (`MODE_PRIVATE`)

| Key | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `night_mode` | `Int` | `AppCompatDelegate.MODE_NIGHT_NO` (`1`) | Stores `MODE_NIGHT_NO` (`1`) or `MODE_NIGHT_YES` (`2`). Note: `resetEverything()` does **not** clear this file. |

---

### F. Android Keystore Entries (`AndroidKeyStore`)
- **Manager**: `KeystoreCrypto` (`security/KeystoreCrypto.kt`)

| Alias | Algorithm | Key Size | Purpose / Mode | Auth Required |
| :--- | :--- | :--- | :--- | :--- |
| `sms_forward_aes_v1` | `AES/GCM/NoPadding` | 256-bit | `PURPOSE_ENCRYPT \| PURPOSE_DECRYPT`, randomized encryption, 12-byte IV, 128-bit auth tag | `false` (must decrypt in background `SmsReceiver` while device/app is locked) |
| `sms_forward_hmac_v1` | `HmacSHA256` | 256-bit | `PURPOSE_SIGN \| PURPOSE_VERIFY` | `false` |

#### Encrypted Binary Blob Format (`KeystoreCrypto`)
```
[ 1 byte: IV length (must be 12) ] [ 12 bytes: GCM IV ] [ N bytes: Ciphertext + 16-byte GCM tag ]
```

---

## 3. In-Memory State (Non-Persisted)

| Component | Structure | Purpose & Lifecycle |
| :--- | :--- | :--- |
| `SessionLockManager` | `@Volatile var isUnlocked: Boolean` | Tracks unlocked UI session; resets to `false` on process death, `ACTION_SCREEN_OFF`, or when all activities stop (`!isChangingConfigurations`). |
| `SmsSentReceiver.trackers` | `LinkedHashMap<Int, AttemptTracker>` (LRU max 32) | Tracks multipart SMS carrier callbacks (`totalParts`, `completedParts`, `anyFailure`) across `PendingIntent` broadcasts. Lost on process kill. |
| `MainActivity` PIN buffers | `StringBuilder` (`lockPinBuffer`, `pinStep1Buffer`, `pinStep2Buffer`) | Transient PIN entry buffers; cleared on verification/save/background lock. |

---

## 4. Backup & Data Extraction Rules

All cloud backups and device-to-device transfers are explicitly disabled across three layers:
1. `AndroidManifest.xml`: `android:allowBackup="false"`
2. `res/xml/backup_rules.xml`: Excludes `file`, `sharedpref`, `database`, and `root` (`path="."`).
3. `res/xml/data_extraction_rules.xml`: Excludes `file`, `sharedpref`, `database`, and `root` (`path="."`) for both `<cloud-backup>` and `<device-transfer>`.

---

## 5. Data Flow Diagram (Frontend ↔ Storage ↔ Transports)

```
MainActivity (UI)
   │  saveSnapshot() / loadSnapshot()
   ▼
SecureSettingsStore ──► KeystoreCrypto (AES-256-GCM) ──► config.enc
   ▲
   │  loadSnapshot() (on incoming SMS)
SmsForwardEngine
   ├──► SmsRouteSender ──► Android SmsManager ──► SmsSentReceiver ──► StatusStore (generic_status_prefs)
   └──► TelegramSender ──► Telegram Bot HTTPS API ────────────────────► StatusStore (generic_status_prefs)
                                                                              │
                                              OnSharedPreferenceChangeListener ┘
                                                                              ▼
                                                                     MainActivity (HOME)
```
