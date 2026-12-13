# Security Audit — SMS Forward

**Audit Scope**: Complete static inspection of `app/src/main/`, `app/build.gradle.kts`, `AndroidManifest.xml`, XML security configs, and workspace root files. No external systems were probed and no secret values are printed in this report.

---

## 1. Security Posture Summary (Strengths Observed)

The application demonstrates strong baseline mobile security engineering for a personal Android utility:
- **Encryption at Rest**: Sensitive settings (`config.enc`), PIN verifiers (`pin_verifier.enc`), and lockout counters (`pin_state.enc`) are encrypted with `AndroidKeyStore` 256-bit `AES/GCM/NoPadding` (12-byte randomized IV, 128-bit tag).
- **Strong PIN KDF + Hardware-Bound Verifier**: 6-digit PINs use `PBKDF2WithHmacSHA256` (120,000 iterations, 16-byte `SecureRandom` salt) wrapped in a Keystore `HmacSHA256` MAC (`sms_forward_hmac_v1`) and verified with constant-time `MessageDigest.isEqual()`.
- **Tamper-Resistant Cooldowns**: Uses monotonic `SystemClock.elapsedRealtime()` + `Settings.Global.BOOT_COUNT` (`PinCooldownPolicy`), preventing wall-clock manipulation bypasses, and fails conservatively (`30s` cooldown) if `pin_state.enc` is tampered with.
- **Screen Capture Protection**: `FLAG_SECURE` is set on `MainActivity` before `setContentView()`, blocking screenshots, screen recording, and recent-apps thumbnails.
- **No Backup / Extraction**: `android:allowBackup="false"` plus explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`.
- **Transport Security**: `usesCleartextTraffic="false"`, `network_security_config.xml` restricts to system CAs, `instanceFollowRedirects = false`, and `TelegramSender` suppresses exception details so bot tokens cannot leak via error banners or `StatusStore`.
- **IPC Hardening**: `SmsReceiver` enforces `android.permission.BROADCAST_SMS`; `SmsSentReceiver` is `exported="false"` and uses explicit `Intent` + `setPackage()` + `FLAG_IMMUTABLE or FLAG_ONE_SHOT`.
- **Release Hardening**: R8 minification & resource shrinking enabled in `release`; `proguard-rules.pro` strips `android.util.Log`.

---

## 2. Security Findings

### Finding 1 — Signing Keystore & Properties in Workspace Root (Mitigated by `.gitignore`)
- **Severity**: **LOW (Resolved in Repo)**
- **Location**: Workspace root (`.gitignore`, `/keystore.properties`, `/release-signing.jks`, `/local.properties`)
- **Verified Evidence**: `.gitignore` now excludes `keystore.properties`, `*.jks`, `*.keystore`, `local.properties`, `.gradle/`, `build/`, and `app/build/`. For shared/CI environments, storing signing credentials outside the project directory via `SIGNING_*` environment variables remains best practice.

---

### Finding 2 — Changing/Disabling PIN Now Verifies Current PIN (Resolved)
- **Status**: **RESOLVED**
- **Location**: `MainActivity.kt` (`PinFlowMode.CHANGE`, `PinFlowMode.DISABLE`, `handleCompletedPinStep`) & `PinManager.kt` (`changePin()`)
- **Verified Evidence**: Changing an existing PIN verifies the current PIN first and saves via `PinManager.changePin(currentPin, newPin)`. Turning off App Lock also requires verifying the current 6-digit PIN before `app.disableAppLock()`.

---

### Finding 3 — Corrupt/Deleted `config.enc` Guarded Against `pin_verifier.enc` Bypass (Resolved)
- **Status**: **RESOLVED**
- **Location**: `MainActivity.kt` (`routeForCurrentSessionState()`, `completeWelcomeAndOpenHome()`)
- **Verified Evidence**: `routeForCurrentSessionState()` checks `app.pinManager.hasPin()` before routing to `Screen.WELCOME`. If `pin_verifier.enc` exists while `config.enc` failed decryption (`!snap.privacyConsentAccepted`), the user must unlock via `APP_LOCK` (or perform destructive `"Forgot PIN? Reset App"`), and `completeWelcomeAndOpenHome()` preserves `appLockEnabled = app.pinManager.hasPin()`.

---

### Finding 4 — Full Privacy Consent Disclosure Displayed on Welcome Screen (Resolved)
- **Status**: **RESOLVED**
- **Location**: `app/src/main/res/layout/screen_welcome.xml` (`tvWelcomePrivacyBody` referencing `@string/privacy_notice_body`)
- **Verified Evidence**: The 4-bullet privacy and authorization notice is now rendered in a card on `screen_welcome.xml` above `"I Understand & Continue →"`.

---

### Finding 5 — Plaintext Sensitive Input & `CharArray` PIN Buffers (Improved)
- **Status**: **IMPROVED**
- **Location**: `MainActivity.kt` (`lockPinChars`, `pinStepChars`, `pinCurrentChars`, `pinNewChars`, `etTgBotToken`, `etTgChatId`, `etSmsDestNumber`)
- **Verified Evidence**: PIN buffers now use fixed `CharArray(6)` arrays explicitly zeroed after use, and `etTgBotToken`, `etTgChatId`, and `etSmsDestNumber` set `EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING` alongside `importantForAutofill="no"`.

---

### Finding 6 — Telegram Bot Token Passed in HTTPS URL Path (External API Constraint)
- **Severity**: **INFO** (Platform Constraint)
- **Location**: `TelegramSender.kt` (line 65)
- **Verified Evidence**: `URL("https://api.telegram.org/bot$token/sendMessage")`.
- **Assessment**: Required by the Telegram Bot API specification (Telegram provides no header-based bot authentication). TLS encrypts the full URL path in transit, `usesCleartextTraffic="false"` prevents downgrade, and `TelegramSender` sanitizes all error messages so the URL/token is never logged or displayed.

---

### Finding 7 — No Certificate Pinning for `api.telegram.org`
- **Severity**: **INFO** (Personal Utility Trade-off)
- **Location**: `app/src/main/res/xml/network_security_config.xml`
- **Assessment**: Trusts all Android system root CAs (`<certificates src="system" />`), excluding user-installed CAs on Android 7+ by default (`targetSdk 35` ignores user CAs unless explicitly added). This is standard and avoids operational breakage when Telegram rotates certificates.

---

### Finding 8 — Dependency & Third-Party Vulnerability Posture
- **Severity**: **INFO**
- **Verified Evidence**: Only 3 runtime AndroidX/Material dependencies (`core-ktx:1.15.0`, `appcompat:1.7.0`, `material:1.12.0`) and zero third-party networking, analytics, or serialization libraries. No live CVE scanner was executed in this offline audit; attack surface is minimal due to the tiny dependency graph.
