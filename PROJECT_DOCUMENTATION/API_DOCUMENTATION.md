# API & Platform Integration Documentation — SMS Forward

**SMS Forward does not expose or consume any custom backend APIs.** It integrates directly with **one external HTTP API** (Telegram Bot API) and **Android platform system APIs** (Telephony, Keystore, Permissions).

---

## 1. External HTTP API: Telegram Bot API

### `sendMessage`
- **Client**: `TelegramSender` (`app/src/main/java/sms/forward/ask/transport/TelegramSender.kt`)
- **Transport**: `javax.net.ssl.HttpsURLConnection`
- **Method**: `POST`
- **Endpoint**: `https://api.telegram.org/bot<botToken>/sendMessage`
- **Network Security Policy**: `res/xml/network_security_config.xml` + `android:usesCleartextTraffic="false"` (TLS required; trusts system CAs only; `instanceFollowRedirects = false`; `useCaches = false`).
- **Authentication**: BotFather token embedded in the URL path (`^\d{6,15}:[A-Za-z0-9_-]{25,64}$` validated by `SettingsValidator`).

#### Request Headers
```http
Content-Type: application/json; charset=utf-8
Accept: application/json
```

#### Request Body (JSON)
```json
{
  "chat_id": "-1001234567890",
  "text": "Fwd from VM-SBICRD-T:\n984138 is the OTP..."
}
```
- Note: `parse_mode` is intentionally omitted so SMS payloads containing `*`, `_`, `<`, `>`, or `[` are sent as safe plain text without Telegram formatting errors or markup injection.

#### Payload Chunking & Bounds
Handled by `MessageFormatter.splitForTelegram()`:
- `TELEGRAM_SAFE_PART_CHARS = 4000` characters per chunk (preferring splits on `\n` or `' '` after `maxChars / 2`).
- `TELEGRAM_MAX_PARTS = 4` (hard cap of ~16,000 characters).
- Messages exceeding 4 chunks fail immediately with `TelegramSplitResult.ExceedsBound` → `"Telegram failed: Message exceeds length limit"`.
- Multiple chunks are sent **sequentially** inside the broadcast deadline.

#### Timeouts & Deadline Enforcement
- **Incoming SMS mode**: Shares the 8,000 ms (`SmsForwardApp.BROADCAST_DEADLINE_MS`) broadcast budget from `SystemClock.elapsedRealtime()` at SMS receipt.
- **Test Connection mode**: Allocates a fresh 8,000 ms window from test start.
- Before each chunk: if `remainingMs < 300L`, aborts with `"Telegram failed: Deadline exceeded"`.
- Per-request socket timeouts:
  - `connectTimeout = minOf(3_000L, remainingMs).coerceAtLeast(300)` ms
  - `readTimeout = remainingMs.coerceAtLeast(300)` ms
- `deadlineExecutor` invokes `activeConn.disconnect()` and `future.cancel(true)` if the 8-second deadline expires mid-request.

#### Response Handling & Error Mapping

| Condition | Result Returned | Generic Status Recorded |
| :--- | :--- | :--- |
| HTTP `200..299` and JSON `ok == true` | `Result.success("Telegram sent")` or `"Telegram sent (N parts)"` | `"Telegram sent ... (HH:mm)"` |
| HTTP `429` | `Result.failure(IOException)` | `"Telegram failed: HTTP 429 rate limit"` |
| Any other non-2xx HTTP code | `Result.failure(IOException)` | `"Telegram failed: HTTP <code>"` |
| HTTP 2xx with JSON `ok != true` | `Result.failure(IOException)` | `"Telegram failed: API rejected request"` |
| `SocketTimeoutException` | `Result.failure(IOException)` | `"Telegram failed: Timeout"` |
| `IOException` | `Result.failure(IOException)` | `"Telegram failed: Network/offline error"` |
| Any other `Throwable` | `Result.failure(IllegalStateException)` | `"Telegram failed: Unexpected error"` |

> **Security Note**: Response body error descriptions and exception messages (which could theoretically echo parts of the request URL) are never surfaced in `Result.failure` or `StatusStore`.

---

## 2. Android System APIs & Broadcast Contracts

### A. Incoming SMS Broadcast (`SmsReceiver`)
- **Action**: `android.provider.Telephony.SMS_RECEIVED` (`Telephony.Sms.Intents.SMS_RECEIVED_ACTION`)
- **Manifest Permission Guard**: `android:permission="android.permission.BROADCAST_SMS"` (`android:exported="true"`) — ensures only the Android system telephony stack can deliver this broadcast.
- **Runtime Permission**: `android.permission.RECEIVE_SMS`
- **Payload Parsing**: `Telephony.Sms.Intents.getMessagesFromIntent(intent)` iterates over all PDUs, takes the first non-empty `originatingAddress` / `displayOriginatingAddress`, and concatenates `messageBody` / `displayMessageBody`.
- **Async Contract**: Uses `goAsync()` (`BroadcastReceiver.PendingResult`) and guarantees `pendingResult.finish()` in `finally` or on early rejection/overload.

### B. Outgoing SMS & SIM Selection (`SmsRouteSender` & `SmsSentReceiver`)
- **Required Runtime Permissions**: `SEND_SMS` and `READ_PHONE_STATE`
- **SIM Discovery**: `SubscriptionManager.activeSubscriptionInfoList` sorted by `simSlotIndex`.
  - Maps `slotIndex` (`0`, `1`) → `slotNumber` (`1`, `2`) and `subscriptionId`.
  - **Fail-Closed Verification**: If `selectedSubscriptionId != -1`, requires an active SIM matching **both** `subscriptionId` and `slotIndex`. If the SIM was removed or swapped, sending fails with `"SMS failed: SIM X unavailable or changed"`.
- **Message Dispatch**:
  - `SmsManager.createForSubscriptionId(selectedSim.subscriptionId)`
  - `smsManager.divideMessage(formattedText)`
  - Single part: `sendTextMessage(destinationNumber, null, parts[0], sentIntents[0], null)`
  - Multi-part: `sendMultipartTextMessage(destinationNumber, null, parts, sentIntents, null)`
- **Carrier Callback (`SmsSentReceiver`)**:
  - Non-exported receiver (`android:exported="false"`).
  - Explicit `PendingIntent.getBroadcast(..., FLAG_IMMUTABLE or FLAG_ONE_SHOT)` with extras `attempt_id`, `part_index`, `total_parts`.
  - Evaluates `resultCode == Activity.RESULT_OK` across all parts; updates `StatusStore` to `"SMS accepted by carrier"` or `"SMS failed: Carrier/radio error"`.

### C. Android Keystore & System Clock APIs
- `KeyStore.getInstance("AndroidKeyStore")` (`AES/GCM/NoPadding`, `HmacSHA256`).
- `SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")` (120,000 iterations).
- `SystemClock.elapsedRealtime()` + `Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)` for monotonic, reboot-aware PIN cooldowns.

---

## 3. Dependency & SDK Integrations

| Dependency | Version | Usage |
| :--- | :--- | :--- |
| `androidx.core:core-ktx` | `1.15.0` | `ViewCompat` / `WindowInsetsCompat` edge-to-edge handling |
| `androidx.appcompat:appcompat` | `1.7.0` | `AppCompatActivity`, `AppCompatDelegate` night mode |
| `com.google.android.material:material` | `1.12.0` | `MaterialButton`, `MaterialCardView`, `MaterialSwitch`, `BottomNavigationView`, `MaterialAlertDialogBuilder` |
| `junit:junit` | `4.13.2` | JVM unit tests |
| `org.json:json` | `20240303` | JVM unit test dependency (not used in APK; Android SDK provides `org.json`) |
