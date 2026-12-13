# SMS Forward — Mind Map & Complete Flow Diagrams

This document separates the application's architecture, UI navigation, background forwarding engine, security/PIN lifecycle, and recommended UX flow into clear, focused visual diagrams.

---

## 1. Complete Application Mind Map (Overview)

```mermaid
flowchart LR
    ROOT["SMS Forward (sms.forward.ask)"]

    ROOT --> UI["UI Layer (MainActivity - 10 Screens)"]
    ROOT --> BG["Background Forwarding Engine"]
    ROOT --> SEC["Security & Privacy"]
    ROOT --> STORE["Local Storage (No Database)"]

    UI --> UI_ONBOARD["Welcome & Permissions"]
    UI --> UI_LOCK["App Lock & PIN Setup"]
    UI --> UI_TABS["Bottom Nav: Home | Setup | Settings"]
    UI_TABS --> UI_HOME["Home: Master & Route Switches + Status"]
    UI_TABS --> UI_SETUP["Setup: SMS Target, Telegram, SIM, Country"]
    UI_TABS --> UI_SETTINGS["Settings: App Lock, Permissions, Theme, Info"]

    BG --> BG_RCV["SmsReceiver (SMS_RECEIVED + goAsync)"]
    BG --> BG_POOL["Bounded Pool (2 threads, 8s deadline)"]
    BG --> BG_LOOP["LoopProtection (E.164 sender == dest)"]
    BG --> BG_SMS["SmsRouteSender (Dual SIM -> SmsSentReceiver)"]
    BG --> BG_TG["TelegramSender (HTTPS POST <= 4 x 4000 chars)"]

    SEC --> SEC_KS["Android Keystore (AES-256-GCM + HMAC-SHA256)"]
    SEC --> SEC_PIN["PinManager (PBKDF2 120k + Monotonic Cooldown)"]
    SEC --> SEC_FLAG["FLAG_SECURE + allowBackup=false + HTTPS only"]

    STORE --> ST_CFG["config.enc (Encrypted SettingsSnapshot)"]
    STORE --> ST_PIN["pin_verifier.enc & pin_state.enc"]
    STORE --> ST_PREFS["StatusStore & Theme Prefs (No SMS History)"]
```

---

## 2. Background Incoming SMS Forwarding Flow (How Forwarding Works)

```mermaid
flowchart TD
    A["Incoming SMS from Carrier"] --> B["Android OS broadcasts SMS_RECEIVED (BROADCAST_SMS)"]
    B --> C["SmsReceiver.onReceive() calls goAsync()"]
    C --> D["Assemble multi-part PDUs & capture elapsedRealtime()"]
    D --> E{"App & payload valid?"}
    E -- "No" --> Z["pendingResult.finish()"]
    E -- "Yes" --> F["SmsForwardApp.dispatchIncomingSms()"]
    F --> G["Schedule 8,000 ms deadlineTimer"]
    F --> H{"Submit to forwardExecutor (2 threads, queue 8)"}
    H -- "Queue Full" --> I["Record 'Skipped: overload' in StatusStore"] --> Z
    H -- "Accepted" --> J["SmsForwardEngine.handleIncoming()"]

    J --> K["Decrypt config.enc via KeystoreCrypto"]
    K --> L{"masterEnabled AND valid active route?"}
    L -- "No" --> Z2["Finish & cancel deadlineTimer"]
    L -- "Yes" --> M["Normalize sender via PhoneNormalizer"]
    M --> N{"LoopProtection: sender E.164 == dest E.164?"}
    N -- "Yes (Loop)" --> Z2
    N -- "No" --> O["Format: 'Fwd from <sender>:\\n<body>'"]

    O --> P{"SMS Route Active & within 8s?"}
    P -- "Yes" --> Q["SmsRouteSender.send()"]
    Q --> Q1{"Permissions & Selected SIM/Slot Match?"}
    Q1 -- "No (Fail Closed)" --> Q2["Record 'SMS failed' in StatusStore"]
    Q1 -- "Yes" --> Q3["divideMessage() -> send via SmsManager"]
    Q3 --> Q4["Record 'SMS queued' -> Async SmsSentReceiver updates Carrier OK/Error"]

    P -- "No" --> R
    Q2 --> R
    Q4 --> R

    R{"Telegram Route Active & within 8s?"}
    R -- "No" --> Z2
    R -- "Yes" --> S["MessageFormatter.splitForTelegram (max 4 x 4000 chars)"]
    S --> T["Sequential HTTPS POST api.telegram.org/bot.../sendMessage"]
    T --> U["Record 'Telegram sent' or sanitized error in StatusStore"]
    U --> Z2
```

---

## 3. UI Navigation & Session Routing Flow (Current Implementation)

```mermaid
flowchart TD
    START["App Launch / MainActivity.onResume()"] --> LOAD["Load SettingsSnapshot from config.enc"]
    LOAD --> C1{"privacyConsentAccepted?"}
    C1 -- "false" --> W["Screen.WELCOME"]
    W --> W_BTN["Tap 'Get Started' -> Request SMS & Phone Permissions"]
    W_BTN --> HOME

    C1 -- "true" --> C2{"appLockEnabled AND hasPin() AND !isUnlocked?"}
    C2 -- "true" --> LOCK["Screen.APP_LOCK (6-Digit PIN)"]
    LOCK -- "Valid PIN" --> HOME
    LOCK -- "5+ Wrong" --> COOL["Monotonic Cooldown (30s..600s)"]
    LOCK -- "Forgot PIN" --> RESET["resetEverything() -> Clear Keys & Files"] --> W

    C2 -- "false (Unlocked)" --> HOME["Bottom Nav: Screen.HOME"]
    HOME <--> SETUP["Bottom Nav: Screen.SETUP"]
    HOME <--> SETTINGS["Bottom Nav: Screen.SETTINGS"]
    SETUP <--> SETTINGS

    HOME --> SMS_SCR["Screen.FORWARD_TO_SMS"]
    HOME --> TG_SCR["Screen.TELEGRAM"]
    HOME --> PERM_SCR["Screen.PERMISSIONS"]

    SETUP --> SMS_SCR
    SETUP --> TG_SCR
    SETUP --> COUNTRY["Country Code Dialog"]

    SETTINGS --> PIN_SCR["Screen.CREATE_CHANGE_PIN"]
    SETTINGS --> PERM_SCR
    SETTINGS --> INFO_SCR["Screen.APP_INFO"]
```

---

## 4. Recommended Improved UX Flow (Proposed UI Reorganization)

```mermaid
flowchart TD
    U_START["First Launch -> Welcome & Full Privacy Notice"] --> U_PERM["Request SMS & Phone Permissions"]
    U_PERM -- "Granted" --> U_HOME["Home (Guided Checklist Banner: Add Target -> Turn On Master)"]
    U_PERM -- "Denied" --> U_GUIDE["Restricted Settings Guidance -> Open Settings or Skip"] --> U_HOME

    subgraph HOME_TAB["HOME (Monitor & Quick Control Only)"]
        H1["Readiness Alert Banner (only if permissions missing or 0 routes)"]
        H2["Master Switch Card (blocks ON if RECEIVE_SMS missing)"]
        H3["Active Route Toggles (SMS / Telegram / Loop Protection)"]
        H4["Stacked Health Rows: Last SMS + Last Telegram"]
    end

    subgraph SETUP_TAB["SETUP (Configure -> Test -> Enable)"]
        S1["Forward To (SMS): 1. Country & Number -> 2. Active SIM Status -> 3. Test SMS -> 4. Enable"]
        S2["Telegram Group: 1. Token & Chat ID -> 2. Test Connection -> 3. Enable"]
        S3["Global Defaults: Country Code (ISO) + Loop Protection"]
    end

    subgraph SETTINGS_TAB["SETTINGS (Security & App)"]
        ST1["App Lock: Verify Current PIN -> New PIN -> Confirm PIN"]
        ST2["Permissions + Dark/Light Mode + App Info"]
    end

    U_HOME --> HOME_TAB
    HOME_TAB <--> SETUP_TAB
    SETUP_TAB <--> SETTINGS_TAB
    S1 -- "First Route Enabled while Master OFF" --> PROMPT["Prompt: 'Start Forwarding Now?' (Turn On Master)"]
    S2 -- "First Route Enabled while Master OFF" --> PROMPT
```

---

## 5. App Lock Session Lifecycle (Auto-Lock & Cooldown Sequence)

```mermaid
sequenceDiagram
    participant User
    participant UI as MainActivity
    participant App as SmsForwardApp
    participant Pin as PinManager & Policy

    User->>UI: Enter 6-digit PIN on APP_LOCK
    UI->>Pin: verifyPin(attempt)
    Pin->>Pin: Check elapsedRealtime() & BOOT_COUNT cooldown
    alt In Cooldown
        Pin-->>UI: LockedOut(remainingMs)
        UI-->>User: Disable keypad + live countdown
    else Allowed
        Pin->>Pin: PBKDF2-HMAC-SHA256 (120k) + Keystore HMAC + isEqual()
        alt Match
            Pin-->>UI: Success (reset failures)
            UI->>App: sessionLockManager.unlock()
            UI-->>User: Navigate to HOME
        else Mismatch
            Pin-->>UI: Invalid(attempts, cooldownMs)
            UI-->>User: Show error / trigger escalating cooldown
        end
    end

    Note over User,App: Later: Screen turns OFF or App moves to background (!isChangingConfigurations)
    App->>App: sessionLockManager.lock()
    User->>UI: Reopen App (onResume)
    UI->>UI: Route to APP_LOCK & clear sensitive UI fields
```
