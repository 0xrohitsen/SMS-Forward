package sms.forward.ask.ui

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import sms.forward.ask.R
import sms.forward.ask.SmsForwardApp
import sms.forward.ask.domain.CountryCatalog
import sms.forward.ask.domain.PhoneNormalizer
import sms.forward.ask.domain.PinCooldownPolicy
import sms.forward.ask.domain.SettingsSnapshot
import sms.forward.ask.domain.SettingsValidator
import sms.forward.ask.security.PinManager
import sms.forward.ask.security.PinVerifyResult
import java.util.Arrays

class MainActivity : AppCompatActivity() {

    private enum class Screen {
        WELCOME,
        APP_LOCK,
        HOME,
        SETUP,
        FORWARD_TO_SMS,
        TELEGRAM,
        SETTINGS,
        CREATE_CHANGE_PIN,
        PERMISSIONS,
        APP_INFO
    }

    private enum class PinFlowMode {
        CREATE,
        CHANGE,
        DISABLE
    }

    private enum class PinStep {
        VERIFY_CURRENT,
        ENTER_NEW,
        CONFIRM_NEW
    }

    companion object {
        private const val REQ_PERMISSIONS = 1001
        private const val REQ_WELCOME_PERMISSIONS = 1002
        private const val TOKEN_MASK_PLACEHOLDER = "********************"
        private const val STATE_CURRENT_SCREEN = "state_current_screen"
        private val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.SEND_SMS
        )
    }

    private class AsteriskTransformationMethod : PasswordTransformationMethod() {
        override fun getTransformation(source: CharSequence, view: View): CharSequence {
            return object : CharSequence {
                override val length: Int get() = source.length
                override fun get(index: Int): Char = '*'
                override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
                    "*".repeat(endIndex - startIndex)
            }
        }
    }

    private lateinit var app: SmsForwardApp
    private val uiHandler = Handler(Looper.getMainLooper())
    private var currentScreen = Screen.HOME
    private val backStack = mutableListOf<Screen>()
    private var isUpdatingUi = false
    private var clearStoredTokenPending = false

    // S01 App Lock keypad buffer (CharArray avoids immutable String allocations for PINs)
    private val lockPinChars = CharArray(PinManager.PIN_LENGTH)
    private var lockPinLen = 0
    private var isVerifyingLockPin = false

    // S07 Create/Change/Disable PIN buffers
    private var pinFlowMode = PinFlowMode.CREATE
    private var pinStep = PinStep.ENTER_NEW
    private val pinStepChars = CharArray(PinManager.PIN_LENGTH)
    private var pinStepLen = 0
    private val pinCurrentChars = CharArray(PinManager.PIN_LENGTH)
    private var hasVerifiedCurrentPin = false
    private val pinNewChars = CharArray(PinManager.PIN_LENGTH)
    private var isPinSetupBusy = false

    // Root + Screen containers
    private lateinit var rootContainer: View
    private lateinit var screenViews: Map<Screen, View>
    private lateinit var bottomNavDivider: View
    private lateinit var bottomNav: BottomNavigationView

    // S00 Welcome
    private lateinit var btnWelcomeGetStarted: MaterialButton

    // S01 App Lock
    private lateinit var lockDots: List<ImageView>
    private lateinit var tvLockError: TextView
    private lateinit var lockKeypadButtons: List<Button>
    private lateinit var lockKeyBack: ImageButton
    private lateinit var btnLockForgotPin: MaterialButton

    // S02 Home
    private lateinit var llHomeAlertBanner: LinearLayout
    private lateinit var ivHomeAlertIcon: ImageView
    private lateinit var tvHomeAlertTitle: TextView
    private lateinit var tvHomeAlertSubtitle: TextView
    private lateinit var btnHomeAlertAction: MaterialButton
    private lateinit var ivHomeMasterIcon: ImageView
    private lateinit var tvHomeMasterTitle: TextView
    private lateinit var tvHomeMasterSubtitle: TextView
    private lateinit var swHomeMaster: MaterialSwitch
    private lateinit var chipHomeSmsTarget: View
    private lateinit var chipHomeTgTarget: View
    private lateinit var tvHomeForwardToStatus: TextView
    private lateinit var tvHomeTelegramStatus: TextView
    private lateinit var swHomeSms: MaterialSwitch
    private lateinit var swHomeTelegram: MaterialSwitch
    private lateinit var swHomeLoop: MaterialSwitch
    private lateinit var ivHomeLastSmsDot: ImageView
    private lateinit var tvHomeLastSmsStatus: TextView
    private lateinit var ivHomeLastTgDot: ImageView
    private lateinit var tvHomeLastTgStatus: TextView

    // S03 Setup
    private lateinit var rowSetupForwardToSms: View
    private lateinit var rowSetupTelegram: View
    private lateinit var tvSetupSmsSummary: TextView
    private lateinit var tvSetupSmsBadge: TextView
    private lateinit var tvSetupTgSummary: TextView
    private lateinit var tvSetupTgBadge: TextView
    private lateinit var swSetupLoop: MaterialSwitch
    private lateinit var rowSetupCountry: View
    private lateinit var tvSetupCountryPill: TextView

    // S04 Forward to SMS
    private lateinit var btnSmsBack: ImageButton
    private lateinit var swSmsScreenEnable: MaterialSwitch
    private lateinit var tvSmsCountryPill: TextView
    private lateinit var etSmsDestNumber: EditText
    private lateinit var btnSmsSaveNumber: ImageButton
    private lateinit var tvSmsNumberFeedback: TextView
    private lateinit var rgSmsScreenSim: RadioGroup
    private lateinit var rbSmsScreenSim1: RadioButton
    private lateinit var rbSmsScreenSim2: RadioButton
    private lateinit var btnSmsTest: MaterialButton
    private lateinit var llSmsStatusBanner: LinearLayout
    private lateinit var ivSmsStatusIcon: ImageView
    private lateinit var tvSmsStatusText: TextView

    // S05 Telegram Forwarding
    private lateinit var btnTgBack: ImageButton
    private lateinit var swTgScreenEnable: MaterialSwitch
    private lateinit var etTgBotToken: EditText
    private lateinit var btnTgClearToken: ImageButton
    private lateinit var etTgChatId: EditText
    private lateinit var btnTgSaveFields: ImageButton
    private lateinit var btnTgTestConnection: MaterialButton
    private lateinit var llTgStatusBanner: LinearLayout
    private lateinit var ivTgStatusIcon: ImageView
    private lateinit var tvTgStatusText: TextView

    // S06 Settings
    private lateinit var rowSettingsAppLock: View
    private lateinit var tvSettingsAppLockState: TextView
    private lateinit var rowSettingsPermissions: View
    private lateinit var swSettingsDarkMode: MaterialSwitch
    private lateinit var rowSettingsAppInfo: View

    // S07 Create / Change / Disable PIN
    private lateinit var btnPinSetupBack: ImageButton
    private lateinit var tvPinSetupStepBadge: TextView
    private lateinit var tvPinSetupTitle: TextView
    private lateinit var tvPinSetupSubtitle: TextView
    private lateinit var setupDots: List<ImageView>
    private lateinit var tvPinSetupError: TextView
    private lateinit var setupKeypadButtons: List<Button>
    private lateinit var setupKeyBack: ImageButton
    private lateinit var btnPinSetupRestart: MaterialButton

    // S08 Permissions
    private lateinit var btnPermBack: ImageButton
    private lateinit var tvPermReceiveSms: TextView
    private lateinit var tvPermSendSms: TextView
    private lateinit var tvPermPhoneState: TextView
    private lateinit var tvPermInternet: TextView
    private lateinit var btnPermRequestMissing: MaterialButton
    private lateinit var btnPermOpenAppSettings: MaterialButton

    // S09 App Info
    private lateinit var btnAppInfoBack: ImageButton
    private lateinit var tvAppInfoVersionHeader: TextView
    private lateinit var tvAppInfoPackage: TextView
    private lateinit var tvAppInfoVersion: TextView
    private lateinit var tvAppInfoBuild: TextView

    private val statusChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        uiHandler.post {
            if (currentScreen == Screen.HOME && !isFinishing && !isDestroyed) {
                renderHomeStatusRows()
            }
        }
    }

    private val lockCooldownTicker = object : Runnable {
        override fun run() {
            if (currentScreen != Screen.APP_LOCK &&
                !(currentScreen == Screen.CREATE_CHANGE_PIN && pinStep == PinStep.VERIFY_CURRENT)
            ) {
                return
            }
            val state = app.pinManager.currentLockoutState()
            val onLockScreen = currentScreen == Screen.APP_LOCK
            if (state.cooldownRemainingMs > 0L) {
                val secs = (state.cooldownRemainingMs + 999L) / 1000L
                val msg = "Too many failed attempts. Wait ${secs}s."
                if (onLockScreen) {
                    tvLockError.text = msg
                    setLockKeypadEnabled(false)
                } else {
                    tvPinSetupError.text = msg
                    setPinSetupKeypadEnabled(false)
                }
                uiHandler.postDelayed(this, 1_000L)
            } else {
                if (onLockScreen) {
                    setLockKeypadEnabled(!isVerifyingLockPin)
                    tvLockError.text = formatIdleFailureCopy(state.failedAttempts)
                } else {
                    setPinSetupKeypadEnabled(!isPinSetupBusy)
                    tvPinSetupError.text = formatIdleFailureCopy(state.failedAttempts)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        setContentView(R.layout.activity_main)
        app = application as SmsForwardApp

        bindViews()
        applyEdgeToEdgeInsets()
        setupListeners()
        setupBackHandler()

        if (savedInstanceState != null) {
            val restored = savedInstanceState.getString(STATE_CURRENT_SCREEN)
            runCatching { Screen.valueOf(restored ?: "") }.getOrNull()?.let {
                currentScreen = it
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_CURRENT_SCREEN, currentScreen.name)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        app.statusStore.registerListener(statusChangeListener)
        routeForCurrentSessionState()
    }

    override fun onPause() {
        super.onPause()
        app.statusStore.unregisterListener(statusChangeListener)
        uiHandler.removeCallbacks(lockCooldownTicker)
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.rootContainer)
        bottomNavDivider = findViewById(R.id.bottomNavDivider)
        bottomNav = findViewById(R.id.bottomNav)

        screenViews = mapOf(
            Screen.WELCOME to findViewById(R.id.screenWelcome),
            Screen.APP_LOCK to findViewById(R.id.screenAppLock),
            Screen.HOME to findViewById(R.id.screenHome),
            Screen.SETUP to findViewById(R.id.screenSetup),
            Screen.FORWARD_TO_SMS to findViewById(R.id.screenForwardToSms),
            Screen.TELEGRAM to findViewById(R.id.screenTelegramForwarding),
            Screen.SETTINGS to findViewById(R.id.screenSettings),
            Screen.CREATE_CHANGE_PIN to findViewById(R.id.screenCreateChangePin),
            Screen.PERMISSIONS to findViewById(R.id.screenPermissions),
            Screen.APP_INFO to findViewById(R.id.screenAppInformation)
        )

        // S00
        btnWelcomeGetStarted = findViewById(R.id.btnWelcomeGetStarted)

        // S01
        lockDots = listOf(
            findViewById(R.id.lockDot0),
            findViewById(R.id.lockDot1),
            findViewById(R.id.lockDot2),
            findViewById(R.id.lockDot3),
            findViewById(R.id.lockDot4),
            findViewById(R.id.lockDot5)
        )
        tvLockError = findViewById(R.id.tvLockError)
        lockKeypadButtons = listOf(
            findViewById(R.id.lockKey0),
            findViewById(R.id.lockKey1),
            findViewById(R.id.lockKey2),
            findViewById(R.id.lockKey3),
            findViewById(R.id.lockKey4),
            findViewById(R.id.lockKey5),
            findViewById(R.id.lockKey6),
            findViewById(R.id.lockKey7),
            findViewById(R.id.lockKey8),
            findViewById(R.id.lockKey9)
        )
        lockKeyBack = findViewById(R.id.lockKeyBack)
        btnLockForgotPin = findViewById(R.id.btnLockForgotPin)

        // S02
        llHomeAlertBanner = findViewById(R.id.llHomeAlertBanner)
        ivHomeAlertIcon = findViewById(R.id.ivHomeAlertIcon)
        tvHomeAlertTitle = findViewById(R.id.tvHomeAlertTitle)
        tvHomeAlertSubtitle = findViewById(R.id.tvHomeAlertSubtitle)
        btnHomeAlertAction = findViewById(R.id.btnHomeAlertAction)
        ivHomeMasterIcon = findViewById(R.id.ivHomeMasterIcon)
        tvHomeMasterTitle = findViewById(R.id.tvHomeMasterTitle)
        tvHomeMasterSubtitle = findViewById(R.id.tvHomeMasterSubtitle)
        swHomeMaster = findViewById(R.id.swHomeMaster)
        chipHomeSmsTarget = findViewById(R.id.chipHomeSmsTarget)
        chipHomeTgTarget = findViewById(R.id.chipHomeTgTarget)
        tvHomeForwardToStatus = findViewById(R.id.tvHomeForwardToStatus)
        tvHomeTelegramStatus = findViewById(R.id.tvHomeTelegramStatus)
        swHomeSms = findViewById(R.id.swHomeSms)
        swHomeTelegram = findViewById(R.id.swHomeTelegram)
        swHomeLoop = findViewById(R.id.swHomeLoop)
        ivHomeLastSmsDot = findViewById(R.id.ivHomeLastSmsDot)
        tvHomeLastSmsStatus = findViewById(R.id.tvHomeLastSmsStatus)
        ivHomeLastTgDot = findViewById(R.id.ivHomeLastTgDot)
        tvHomeLastTgStatus = findViewById(R.id.tvHomeLastTgStatus)

        // S03
        rowSetupForwardToSms = findViewById(R.id.rowSetupForwardToSms)
        rowSetupTelegram = findViewById(R.id.rowSetupTelegram)
        tvSetupSmsSummary = findViewById(R.id.tvSetupSmsSummary)
        tvSetupSmsBadge = findViewById(R.id.tvSetupSmsBadge)
        tvSetupTgSummary = findViewById(R.id.tvSetupTgSummary)
        tvSetupTgBadge = findViewById(R.id.tvSetupTgBadge)
        swSetupLoop = findViewById(R.id.swSetupLoop)
        rowSetupCountry = findViewById(R.id.rowSetupCountry)
        tvSetupCountryPill = findViewById(R.id.tvSetupCountryPill)

        // S04
        btnSmsBack = findViewById(R.id.btnSmsBack)
        swSmsScreenEnable = findViewById(R.id.swSmsScreenEnable)
        tvSmsCountryPill = findViewById(R.id.tvSmsCountryPill)
        etSmsDestNumber = findViewById(R.id.etSmsDestNumber)
        etSmsDestNumber.imeOptions = etSmsDestNumber.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        btnSmsSaveNumber = findViewById(R.id.btnSmsSaveNumber)
        tvSmsNumberFeedback = findViewById(R.id.tvSmsNumberFeedback)
        rgSmsScreenSim = findViewById(R.id.rgSmsScreenSim)
        rbSmsScreenSim1 = findViewById(R.id.rbSmsScreenSim1)
        rbSmsScreenSim2 = findViewById(R.id.rbSmsScreenSim2)
        btnSmsTest = findViewById(R.id.btnSmsTest)
        llSmsStatusBanner = findViewById(R.id.llSmsStatusBanner)
        ivSmsStatusIcon = findViewById(R.id.ivSmsStatusIcon)
        tvSmsStatusText = findViewById(R.id.tvSmsStatusText)

        // S05
        btnTgBack = findViewById(R.id.btnTgBack)
        swTgScreenEnable = findViewById(R.id.swTgScreenEnable)
        etTgBotToken = findViewById(R.id.etTgBotToken)
        etTgBotToken.transformationMethod = AsteriskTransformationMethod()
        etTgBotToken.imeOptions = etTgBotToken.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        btnTgClearToken = findViewById(R.id.btnTgClearToken)
        etTgChatId = findViewById(R.id.etTgChatId)
        etTgChatId.imeOptions = etTgChatId.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        btnTgSaveFields = findViewById(R.id.btnTgSaveFields)
        btnTgTestConnection = findViewById(R.id.btnTgTestConnection)
        llTgStatusBanner = findViewById(R.id.llTgStatusBanner)
        ivTgStatusIcon = findViewById(R.id.ivTgStatusIcon)
        tvTgStatusText = findViewById(R.id.tvTgStatusText)

        // S06
        rowSettingsAppLock = findViewById(R.id.rowSettingsAppLock)
        tvSettingsAppLockState = findViewById(R.id.tvSettingsAppLockState)
        rowSettingsPermissions = findViewById(R.id.rowSettingsPermissions)
        swSettingsDarkMode = findViewById(R.id.swSettingsDarkMode)
        rowSettingsAppInfo = findViewById(R.id.rowSettingsAppInfo)

        // S07
        btnPinSetupBack = findViewById(R.id.btnPinSetupBack)
        tvPinSetupStepBadge = findViewById(R.id.tvPinSetupStepBadge)
        tvPinSetupTitle = findViewById(R.id.tvPinSetupTitle)
        tvPinSetupSubtitle = findViewById(R.id.tvPinSetupSubtitle)
        setupDots = listOf(
            findViewById(R.id.setupDot0),
            findViewById(R.id.setupDot1),
            findViewById(R.id.setupDot2),
            findViewById(R.id.setupDot3),
            findViewById(R.id.setupDot4),
            findViewById(R.id.setupDot5)
        )
        tvPinSetupError = findViewById(R.id.tvPinSetupError)
        setupKeypadButtons = listOf(
            findViewById(R.id.setupKey0),
            findViewById(R.id.setupKey1),
            findViewById(R.id.setupKey2),
            findViewById(R.id.setupKey3),
            findViewById(R.id.setupKey4),
            findViewById(R.id.setupKey5),
            findViewById(R.id.setupKey6),
            findViewById(R.id.setupKey7),
            findViewById(R.id.setupKey8),
            findViewById(R.id.setupKey9)
        )
        setupKeyBack = findViewById(R.id.setupKeyBack)
        btnPinSetupRestart = findViewById(R.id.btnPinSetupRestart)

        // S08
        btnPermBack = findViewById(R.id.btnPermBack)
        tvPermReceiveSms = findViewById(R.id.tvPermReceiveSms)
        tvPermSendSms = findViewById(R.id.tvPermSendSms)
        tvPermPhoneState = findViewById(R.id.tvPermPhoneState)
        tvPermInternet = findViewById(R.id.tvPermInternet)
        btnPermRequestMissing = findViewById(R.id.btnPermRequestMissing)
        btnPermOpenAppSettings = findViewById(R.id.btnPermOpenAppSettings)

        // S09
        btnAppInfoBack = findViewById(R.id.btnAppInfoBack)
        tvAppInfoVersionHeader = findViewById(R.id.tvAppInfoVersionHeader)
        tvAppInfoPackage = findViewById(R.id.tvAppInfoPackage)
        tvAppInfoVersion = findViewById(R.id.tvAppInfoVersion)
        tvAppInfoBuild = findViewById(R.id.tvAppInfoBuild)
    }

    private fun applyEdgeToEdgeInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { v, insets ->
            val sysBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            insets
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackNavigation()
            }
        })
    }

    private fun handleBackNavigation() {
        when (currentScreen) {
            Screen.FORWARD_TO_SMS -> {
                saveSmsDestinationInput(silentIfEmpty = true)
                popBackStackOrHome()
            }
            Screen.TELEGRAM -> {
                saveTelegramInputs(silentIfEmpty = true)
                popBackStackOrHome()
            }
            Screen.CREATE_CHANGE_PIN -> {
                clearPinSetupBuffers()
                popBackStackOrHome()
            }
            Screen.PERMISSIONS, Screen.APP_INFO -> {
                popBackStackOrHome()
            }
            Screen.SETUP, Screen.SETTINGS -> {
                navigateTo(Screen.HOME, addToBackStack = false)
            }
            Screen.WELCOME, Screen.APP_LOCK, Screen.HOME -> {
                finish()
            }
        }
    }

    private fun popBackStackOrHome() {
        val target = backStack.removeLastOrNull() ?: Screen.HOME
        navigateTo(target, addToBackStack = false)
    }

    private fun setupListeners() {
        // S00 Welcome
        btnWelcomeGetStarted.setOnClickListener {
            val missing = missingPermissions()
            if (missing.isNotEmpty()) {
                requestPermissions(missing.toTypedArray(), REQ_WELCOME_PERMISSIONS)
            } else {
                completeWelcomeAndOpenHome()
            }
        }

        // S01 App Lock Keypad
        lockKeypadButtons.forEach { btn ->
            btn.setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onLockDigitPressed(btn.text.toString())
            }
        }
        lockKeyBack.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            if (!isVerifyingLockPin && lockPinLen > 0) {
                lockPinLen--
                lockPinChars[lockPinLen] = '\u0000'
                updateLockDots()
            }
        }
        btnLockForgotPin.setOnClickListener { confirmDestructiveReset() }

        // Bottom Navigation
        bottomNav.setOnItemSelectedListener { item ->
            if (isUpdatingUi) return@setOnItemSelectedListener true
            val target = when (item.itemId) {
                R.id.nav_home -> Screen.HOME
                R.id.nav_setup -> Screen.SETUP
                R.id.nav_settings -> Screen.SETTINGS
                else -> return@setOnItemSelectedListener false
            }
            backStack.clear()
            navigateTo(target, addToBackStack = false)
            true
        }

        // S02 Home switches & chips
        swHomeMaster.setOnCheckedChangeListener { _, checked ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            handleMasterToggle(checked)
        }
        swHomeSms.setOnCheckedChangeListener { _, checked ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            handleSmsToggle(checked, openSetupIfIncomplete = true)
        }
        swHomeTelegram.setOnCheckedChangeListener { _, checked ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            handleTelegramToggle(checked, openSetupIfIncomplete = true)
        }
        swHomeLoop.setOnCheckedChangeListener { _, checked ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            saveLoopProtection(checked)
        }
        chipHomeSmsTarget.setOnClickListener { navigateTo(Screen.FORWARD_TO_SMS, addToBackStack = true) }
        chipHomeTgTarget.setOnClickListener { navigateTo(Screen.TELEGRAM, addToBackStack = true) }

        // S03 Setup
        rowSetupForwardToSms.setOnClickListener { navigateTo(Screen.FORWARD_TO_SMS, addToBackStack = true) }
        rowSetupTelegram.setOnClickListener { navigateTo(Screen.TELEGRAM, addToBackStack = true) }
        swSetupLoop.setOnCheckedChangeListener { _, checked ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            saveLoopProtection(checked)
        }
        rowSetupCountry.setOnClickListener { showCountryPickerDialog() }

        // S04 Forward to SMS
        btnSmsBack.setOnClickListener { handleBackNavigation() }
        tvSmsCountryPill.setOnClickListener { showCountryPickerDialog() }
        btnSmsSaveNumber.setOnClickListener { saveSmsDestinationInput(silentIfEmpty = false) }
        etSmsDestNumber.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                saveSmsDestinationInput(silentIfEmpty = false)
                true
            } else {
                false
            }
        }
        etSmsDestNumber.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingUi) return
                updateLiveSmsNumberHint(s?.toString().orEmpty())
                setBannerState(
                    banner = llSmsStatusBanner,
                    icon = ivSmsStatusIcon,
                    text = tvSmsStatusText,
                    isError = null,
                    message = "Not tested"
                )
            }
        })
        rgSmsScreenSim.setOnCheckedChangeListener { _, checkedId ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            val slot = if (checkedId == R.id.rbSmsScreenSim2) 1 else 0
            saveSelectedSimSlot(slot)
        }
        btnSmsTest.setOnClickListener { handleTestSms() }
        swSmsScreenEnable.setOnCheckedChangeListener { _, checked ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            if (checked) {
                saveSmsDestinationInput(silentIfEmpty = false)
            }
            handleSmsToggle(checked, openSetupIfIncomplete = false)
        }

        // S05 Telegram Forwarding
        btnTgBack.setOnClickListener { handleBackNavigation() }
        btnTgClearToken.setOnClickListener {
            clearStoredTokenPending = true
            isUpdatingUi = true
            etTgBotToken.setText("")
            isUpdatingUi = false
            val cur = app.settingsStore.loadSnapshot()
            app.settingsStore.saveSnapshot(
                cur.copy(
                    telegramBotToken = "",
                    telegramEnabled = false,
                    masterEnabled = cur.masterEnabled && cur.smsEnabled
                )
            )
            isUpdatingUi = true
            swTgScreenEnable.isChecked = false
            isUpdatingUi = false
            setTelegramStatusBanner(isError = null, message = "Token cleared • Not tested")
            Toast.makeText(this, "Bot token cleared", Toast.LENGTH_SHORT).show()
        }
        etTgBotToken.setOnFocusChangeListener { _, hasFocus ->
            val currentText = etTgBotToken.text?.toString().orEmpty()
            if (hasFocus && currentText == TOKEN_MASK_PLACEHOLDER) {
                isUpdatingUi = true
                etTgBotToken.setText("")
                isUpdatingUi = false
            } else if (!hasFocus && currentText.isEmpty() && !clearStoredTokenPending) {
                if (app.settingsStore.loadSnapshot().telegramBotToken.isNotBlank()) {
                    isUpdatingUi = true
                    etTgBotToken.setText(TOKEN_MASK_PLACEHOLDER)
                    isUpdatingUi = false
                }
            }
        }
        val tgInputWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingUi) return
                val tokenText = etTgBotToken.text?.toString().orEmpty()
                if (tokenText.isNotEmpty() && tokenText != TOKEN_MASK_PLACEHOLDER) {
                    clearStoredTokenPending = false
                }
                setTelegramStatusBanner(isError = null, message = "Not tested")
            }
        }
        etTgBotToken.addTextChangedListener(tgInputWatcher)
        etTgChatId.addTextChangedListener(tgInputWatcher)
        btnTgSaveFields.setOnClickListener { saveTelegramInputs(silentIfEmpty = false) }
        etTgChatId.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                saveTelegramInputs(silentIfEmpty = false)
                true
            } else {
                false
            }
        }
        btnTgTestConnection.setOnClickListener { handleTestTelegram() }
        swTgScreenEnable.setOnCheckedChangeListener { _, checked ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            if (checked) {
                saveTelegramInputs(silentIfEmpty = false)
            }
            handleTelegramToggle(checked, openSetupIfIncomplete = false)
        }

        // S06 Settings
        rowSettingsAppLock.setOnClickListener { handleAppLockRowClick() }
        rowSettingsPermissions.setOnClickListener { navigateTo(Screen.PERMISSIONS, addToBackStack = true) }
        swSettingsDarkMode.setOnCheckedChangeListener { _, checked ->
            if (isUpdatingUi) return@setOnCheckedChangeListener
            val mode = if (checked) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
            app.setNightModePreference(mode)
        }
        rowSettingsAppInfo.setOnClickListener { navigateTo(Screen.APP_INFO, addToBackStack = true) }

        // S07 Create / Change / Disable PIN Keypad
        btnPinSetupBack.setOnClickListener { handleBackNavigation() }
        setupKeypadButtons.forEach { btn ->
            btn.setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onPinSetupDigitPressed(btn.text.toString())
            }
        }
        setupKeyBack.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onPinSetupBackspace()
        }
        btnPinSetupRestart.setOnClickListener {
            Arrays.fill(pinNewChars, '\u0000')
            clearPinStepBuffer()
            pinStep = PinStep.ENTER_NEW
            renderPinSetupStep()
        }

        // S08 Permissions
        btnPermBack.setOnClickListener { handleBackNavigation() }
        btnPermRequestMissing.setOnClickListener { requestMissingPermissions() }
        btnPermOpenAppSettings.setOnClickListener { openAppDetailsSettings() }

        // S09 App Info
        btnAppInfoBack.setOnClickListener { handleBackNavigation() }
    }

    private fun routeForCurrentSessionState() {
        val snap = app.settingsStore.loadSnapshot()
        val hasPin = app.pinManager.hasPin()

        // Fail-closed: if a PIN verifier exists on disk (even if config.enc was corrupted/missing),
        // require unlock before accessing Welcome or app UI.
        val lockActive = hasPin && (snap.appLockEnabled || !snap.privacyConsentAccepted)
        if (lockActive && !app.sessionLockManager.isUnlocked) {
            if (currentScreen != Screen.APP_LOCK) {
                clearSensitiveFields()
            }
            navigateTo(Screen.APP_LOCK, addToBackStack = false)
            return
        }

        if (!snap.privacyConsentAccepted) {
            backStack.clear()
            navigateTo(Screen.WELCOME, addToBackStack = false)
            return
        }

        if (!lockActive) {
            app.sessionLockManager.unlock()
        }

        val target = if (currentScreen == Screen.WELCOME || currentScreen == Screen.APP_LOCK) {
            Screen.HOME
        } else {
            currentScreen
        }
        navigateTo(target, addToBackStack = false)
    }

    private fun navigateTo(screen: Screen, addToBackStack: Boolean) {
        if (addToBackStack && currentScreen != screen) {
            backStack.add(currentScreen)
        }
        currentScreen = screen

        screenViews.forEach { (key, view) ->
            view.visibility = if (key == screen) View.VISIBLE else View.GONE
        }

        val showBottomNav = screen == Screen.HOME || screen == Screen.SETUP || screen == Screen.SETTINGS
        bottomNav.visibility = if (showBottomNav) View.VISIBLE else View.GONE
        bottomNavDivider.visibility = if (showBottomNav) View.VISIBLE else View.GONE

        if (showBottomNav) {
            val menuId = when (screen) {
                Screen.HOME -> R.id.nav_home
                Screen.SETUP -> R.id.nav_setup
                Screen.SETTINGS -> R.id.nav_settings
                else -> R.id.nav_home
            }
            if (bottomNav.selectedItemId != menuId) {
                isUpdatingUi = true
                bottomNav.selectedItemId = menuId
                isUpdatingUi = false
            }
        }

        uiHandler.removeCallbacks(lockCooldownTicker)
        refreshScreen(screen)
    }

    private fun refreshScreen(screen: Screen) {
        val snap = app.settingsStore.loadSnapshot()
        when (screen) {
            Screen.WELCOME -> Unit
            Screen.APP_LOCK -> {
                clearLockPinBuffer()
                isVerifyingLockPin = false
                updateLockDots()
                uiHandler.post(lockCooldownTicker)
            }
            Screen.HOME -> refreshHome(snap)
            Screen.SETUP -> refreshSetup(snap)
            Screen.FORWARD_TO_SMS -> refreshForwardToSms(snap)
            Screen.TELEGRAM -> refreshTelegramScreen(snap)
            Screen.SETTINGS -> refreshSettings(snap)
            Screen.CREATE_CHANGE_PIN -> resetPinSetupScreen()
            Screen.PERMISSIONS -> refreshPermissionsScreen()
            Screen.APP_INFO -> refreshAppInfoScreen()
        }
    }

    private fun refreshHome(snap: SettingsSnapshot) {
        val validation = SettingsValidator.validate(snap)
        val smsReady = snap.smsEnabled && validation.isSmsRouteValid
        val tgReady = snap.telegramEnabled && validation.isTelegramRouteValid
        val masterActive = snap.masterEnabled && (smsReady || tgReady)

        isUpdatingUi = true
        swHomeMaster.isChecked = masterActive
        swHomeSms.isChecked = snap.smsEnabled
        swHomeTelegram.isChecked = snap.telegramEnabled
        swHomeLoop.isChecked = snap.loopProtectionEnabled
        isUpdatingUi = false

        tvHomeMasterTitle.text = if (masterActive) "Forwarding Active" else "Forwarding Disabled"
        tvHomeMasterSubtitle.text = if (masterActive) {
            "Forwarding incoming SMS automatically"
        } else {
            "Turn on to start forwarding"
        }
        ivHomeMasterIcon.setColorFilter(
            getColor(if (masterActive) R.color.accent_blue else R.color.text_secondary)
        )

        if (snap.destinationNumber.isNotBlank()) {
            tvHomeForwardToStatus.text = "SMS: ${snap.destinationNumber} • SIM ${snap.selectedSimSlot + 1}"
            tvHomeForwardToStatus.setTextColor(getColor(R.color.text_primary))
        } else {
            tvHomeForwardToStatus.text = "SMS: Not set"
            tvHomeForwardToStatus.setTextColor(getColor(R.color.danger_primary))
        }

        if (snap.telegramBotToken.isNotBlank() && snap.telegramChatId.isNotBlank()) {
            tvHomeTelegramStatus.text = "TG: ${snap.telegramChatId}"
            tvHomeTelegramStatus.setTextColor(getColor(R.color.text_primary))
        } else {
            tvHomeTelegramStatus.text = "TG: Not set"
            tvHomeTelegramStatus.setTextColor(getColor(R.color.danger_primary))
        }

        updateHomeReadinessBanner(snap, smsReady, tgReady)
        renderHomeStatusRows()
    }

    private fun updateHomeReadinessBanner(
        snap: SettingsSnapshot,
        smsReady: Boolean,
        tgReady: Boolean
    ) {
        val hasReceiveSms = hasPermission(Manifest.permission.RECEIVE_SMS)
        val smsPermMissing = snap.smsEnabled &&
            (!hasPermission(Manifest.permission.SEND_SMS) || !hasPermission(Manifest.permission.READ_PHONE_STATE))

        when {
            !hasReceiveSms || smsPermMissing -> {
                llHomeAlertBanner.visibility = View.VISIBLE
                llHomeAlertBanner.setBackgroundResource(R.drawable.error_banner_bg)
                ivHomeAlertIcon.setColorFilter(getColor(R.color.danger_primary))
                tvHomeAlertTitle.text = "Permissions Needed"
                tvHomeAlertTitle.setTextColor(getColor(R.color.danger_primary))
                tvHomeAlertSubtitle.text = "Grant SMS & Phone permissions so forwarding can run."
                btnHomeAlertAction.text = "Fix"
                btnHomeAlertAction.setOnClickListener {
                    navigateTo(Screen.PERMISSIONS, addToBackStack = true)
                }
            }
            !smsReady && !tgReady -> {
                llHomeAlertBanner.visibility = View.VISIBLE
                llHomeAlertBanner.setBackgroundResource(R.drawable.info_banner_bg)
                ivHomeAlertIcon.setColorFilter(getColor(R.color.accent_blue))
                tvHomeAlertTitle.text = "Setup Needed"
                tvHomeAlertTitle.setTextColor(getColor(R.color.accent_blue))
                tvHomeAlertSubtitle.text = "Add an SMS number or Telegram group to begin."
                btnHomeAlertAction.text = "Setup"
                btnHomeAlertAction.setOnClickListener {
                    navigateTo(Screen.SETUP, addToBackStack = false)
                }
            }
            else -> {
                llHomeAlertBanner.visibility = View.GONE
            }
        }
    }

    private fun renderHomeStatusRows() {
        val status = app.statusStore.load()
        tvHomeLastSmsStatus.text = status.lastSmsStatus
        tvHomeLastTgStatus.text = status.lastTelegramStatus
        tintStatusDot(ivHomeLastSmsDot, status.lastSmsStatus)
        tintStatusDot(ivHomeLastTgDot, status.lastTelegramStatus)
    }

    private fun tintStatusDot(dot: ImageView, statusText: String) {
        val lower = statusText.lowercase()
        val colorRes = when {
            statusText == "—" -> R.color.text_secondary
            lower.contains("failed") || lower.contains("skipped") || lower.contains("error") -> R.color.danger_primary
            else -> R.color.success_primary
        }
        dot.setColorFilter(getColor(colorRes))
    }

    private fun refreshSetup(snap: SettingsSnapshot) {
        val validation = SettingsValidator.validate(snap)

        isUpdatingUi = true
        swSetupLoop.isChecked = snap.loopProtectionEnabled
        isUpdatingUi = false

        if (snap.destinationNumber.isNotBlank()) {
            tvSetupSmsSummary.text = "${snap.destinationNumber} • SIM ${snap.selectedSimSlot + 1}"
            val (badge, color) = when {
                snap.smsEnabled && validation.isSmsRouteValid -> "Active" to R.color.success_primary
                validation.isSmsRouteValid -> "Paused" to R.color.text_secondary
                else -> "Invalid" to R.color.danger_primary
            }
            tvSetupSmsBadge.text = badge
            tvSetupSmsBadge.setTextColor(getColor(color))
        } else {
            tvSetupSmsSummary.text = "Set the phone number & SIM"
            tvSetupSmsBadge.text = "Not set"
            tvSetupSmsBadge.setTextColor(getColor(R.color.danger_primary))
        }

        if (snap.telegramChatId.isNotBlank() && snap.telegramBotToken.isNotBlank()) {
            tvSetupTgSummary.text = "Group ${snap.telegramChatId}"
            val (badge, color) = when {
                snap.telegramEnabled && validation.isTelegramRouteValid -> "Active" to R.color.success_primary
                validation.isTelegramRouteValid -> "Paused" to R.color.text_secondary
                else -> "Invalid" to R.color.danger_primary
            }
            tvSetupTgBadge.text = badge
            tvSetupTgBadge.setTextColor(getColor(color))
        } else {
            tvSetupTgSummary.text = "Configure your group"
            tvSetupTgBadge.text = "Not set"
            tvSetupTgBadge.setTextColor(getColor(R.color.danger_primary))
        }

        val country = CountryCatalog.resolve(snap.defaultCountryIso, snap.defaultCountryCallingCode)
        tvSetupCountryPill.text = "${country.shortLabel()} ▾"
    }

    private fun refreshForwardToSms(snap: SettingsSnapshot) {
        isUpdatingUi = true
        swSmsScreenEnable.isChecked = snap.smsEnabled
        rbSmsScreenSim1.isChecked = snap.selectedSimSlot == 0
        rbSmsScreenSim2.isChecked = snap.selectedSimSlot == 1
        etSmsDestNumber.setText(snap.destinationNumber)
        isUpdatingUi = false

        val country = CountryCatalog.resolve(snap.defaultCountryIso, snap.defaultCountryCallingCode)
        tvSmsCountryPill.text = "${country.shortLabel()} ▾"
        updateSimRadioLabels()
        updateLiveSmsNumberHint(snap.destinationNumber)
        setBannerState(
            banner = llSmsStatusBanner,
            icon = ivSmsStatusIcon,
            text = tvSmsStatusText,
            isError = null,
            message = "Not tested"
        )
    }

    private fun updateSimRadioLabels() {
        if (!hasPermission(Manifest.permission.READ_PHONE_STATE)) {
            rbSmsScreenSim1.text = "SIM 1"
            rbSmsScreenSim2.text = "SIM 2"
            return
        }
        val activeSlots = app.smsRouteSender.getActiveSims().map { it.slotIndex }.toSet()
        rbSmsScreenSim1.text = if (0 in activeSlots) "SIM 1 (Ready)" else "SIM 1 (No SIM)"
        rbSmsScreenSim2.text = if (1 in activeSlots) "SIM 2 (Ready)" else "SIM 2 (No SIM)"
    }

    private fun refreshTelegramScreen(snap: SettingsSnapshot) {
        isUpdatingUi = true
        clearStoredTokenPending = false
        swTgScreenEnable.isChecked = snap.telegramEnabled
        etTgBotToken.setText(if (snap.telegramBotToken.isNotBlank()) TOKEN_MASK_PLACEHOLDER else "")
        etTgChatId.setText(snap.telegramChatId)
        isUpdatingUi = false
        setTelegramStatusBanner(isError = null, message = "Not tested")
    }

    private fun refreshSettings(snap: SettingsSnapshot) {
        val lockOn = snap.appLockEnabled && app.pinManager.hasPin()
        tvSettingsAppLockState.text = if (lockOn) "On" else "Off"
        tvSettingsAppLockState.setTextColor(
            getColor(if (lockOn) R.color.accent_blue else R.color.text_secondary)
        )

        isUpdatingUi = true
        swSettingsDarkMode.isChecked = app.getNightModePreference() == AppCompatDelegate.MODE_NIGHT_YES
        isUpdatingUi = false
    }

    private fun refreshPermissionsScreen() {
        fun setBadge(view: TextView, granted: Boolean) {
            view.text = if (granted) "Granted" else "Not granted"
            view.setTextColor(getColor(if (granted) R.color.success_primary else R.color.danger_primary))
        }
        setBadge(tvPermReceiveSms, hasPermission(Manifest.permission.RECEIVE_SMS))
        setBadge(tvPermSendSms, hasPermission(Manifest.permission.SEND_SMS))
        setBadge(tvPermPhoneState, hasPermission(Manifest.permission.READ_PHONE_STATE))
        setBadge(tvPermInternet, hasPermission(Manifest.permission.INTERNET))
    }

    private fun refreshAppInfoScreen() {
        val pkgInfo = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        val versionName = pkgInfo?.versionName ?: "1.0.0"
        val buildCode = pkgInfo?.longVersionCode ?: 1L
        tvAppInfoVersionHeader.text = "Version $versionName"
        tvAppInfoPackage.text = packageName
        tvAppInfoVersion.text = versionName
        tvAppInfoBuild.text = buildCode.toString()
    }

    // --- Forwarding State Mutations ---

    private fun handleMasterToggle(requestedOn: Boolean) {
        val cur = app.settingsStore.loadSnapshot()
        if (!requestedOn) {
            val updated = cur.copy(masterEnabled = false)
            app.settingsStore.saveSnapshot(updated)
            refreshHome(updated)
            return
        }

        val missingSmsPerms = !hasPermission(Manifest.permission.RECEIVE_SMS) ||
            (cur.smsEnabled && (!hasPermission(Manifest.permission.SEND_SMS) || !hasPermission(Manifest.permission.READ_PHONE_STATE)))
        if (missingSmsPerms) {
            isUpdatingUi = true
            swHomeMaster.isChecked = false
            isUpdatingUi = false
            MaterialAlertDialogBuilder(this)
                .setTitle("Permissions Required")
                .setMessage("Grant required SMS and Phone permissions before activating forwarding.")
                .setPositiveButton("Open Permissions") { _, _ ->
                    navigateTo(Screen.PERMISSIONS, addToBackStack = true)
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val validation = SettingsValidator.validate(cur.copy(masterEnabled = true))
        val ready = (cur.smsEnabled && validation.isSmsRouteValid) ||
            (cur.telegramEnabled && validation.isTelegramRouteValid)
        if (!ready) {
            isUpdatingUi = true
            swHomeMaster.isChecked = false
            isUpdatingUi = false
            MaterialAlertDialogBuilder(this)
                .setTitle("Setup Needed")
                .setMessage("Enable and configure at least one route (SMS or Telegram) in Setup before turning forwarding on.")
                .setPositiveButton("Open Setup") { _, _ -> navigateTo(Screen.SETUP, addToBackStack = false) }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val updated = cur.copy(masterEnabled = true)
        app.settingsStore.saveSnapshot(updated)
        refreshHome(updated)
    }

    private fun handleSmsToggle(requestedOn: Boolean, openSetupIfIncomplete: Boolean) {
        val cur = app.settingsStore.loadSnapshot()
        if (!requestedOn) {
            val turnMasterOff = cur.masterEnabled && !cur.telegramEnabled
            val updated = cur.copy(smsEnabled = false, masterEnabled = cur.masterEnabled && !turnMasterOff)
            app.settingsStore.saveSnapshot(updated)
            if (currentScreen == Screen.HOME) refreshHome(updated)
            return
        }

        val candidate = cur.copy(smsEnabled = true)
        val validation = SettingsValidator.validate(candidate)
        if (!validation.isSmsRouteValid) {
            isUpdatingUi = true
            swHomeSms.isChecked = false
            swSmsScreenEnable.isChecked = false
            isUpdatingUi = false
            if (openSetupIfIncomplete) {
                Toast.makeText(this, "Enter destination number first", Toast.LENGTH_SHORT).show()
                navigateTo(Screen.FORWARD_TO_SMS, addToBackStack = true)
            } else {
                Toast.makeText(this, "Enter a valid destination phone number first", Toast.LENGTH_SHORT).show()
            }
            return
        }

        val subId = resolveBestSubId(cur.selectedSimSlot, cur.selectedSubscriptionId)
        val updated = candidate.copy(selectedSubscriptionId = subId)
        app.settingsStore.saveSnapshot(updated)
        if (currentScreen == Screen.HOME) refreshHome(updated)
        maybePromptActivateMaster(updated)
    }

    private fun handleTelegramToggle(requestedOn: Boolean, openSetupIfIncomplete: Boolean) {
        val cur = app.settingsStore.loadSnapshot()
        if (!requestedOn) {
            val turnMasterOff = cur.masterEnabled && !cur.smsEnabled
            val updated = cur.copy(telegramEnabled = false, masterEnabled = cur.masterEnabled && !turnMasterOff)
            app.settingsStore.saveSnapshot(updated)
            if (currentScreen == Screen.HOME) refreshHome(updated)
            return
        }

        val candidate = cur.copy(telegramEnabled = true)
        val validation = SettingsValidator.validate(candidate)
        if (!validation.isTelegramRouteValid) {
            isUpdatingUi = true
            swHomeTelegram.isChecked = false
            swTgScreenEnable.isChecked = false
            isUpdatingUi = false
            if (openSetupIfIncomplete) {
                Toast.makeText(this, "Configure bot token and group ID first", Toast.LENGTH_SHORT).show()
                navigateTo(Screen.TELEGRAM, addToBackStack = true)
            } else {
                Toast.makeText(this, "Enter valid bot token and group chat ID first", Toast.LENGTH_SHORT).show()
            }
            return
        }

        app.settingsStore.saveSnapshot(candidate)
        if (currentScreen == Screen.HOME) refreshHome(candidate)
        maybePromptActivateMaster(candidate)
    }

    private fun maybePromptActivateMaster(updated: SettingsSnapshot) {
        if (updated.masterEnabled || !hasPermission(Manifest.permission.RECEIVE_SMS)) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Start Forwarding Now?")
            .setMessage("Your route is enabled, but Master Forwarding is currently off. Turn on Master Forwarding now?")
            .setPositiveButton("Turn On") { _, _ ->
                handleMasterToggle(true)
            }
            .setNegativeButton("Keep Paused", null)
            .show()
    }

    private fun saveLoopProtection(enabled: Boolean) {
        val cur = app.settingsStore.loadSnapshot()
        app.settingsStore.saveSnapshot(cur.copy(loopProtectionEnabled = enabled))
    }

    private fun saveSelectedSimSlot(slot: Int) {
        val cur = app.settingsStore.loadSnapshot()
        val subId = app.smsRouteSender.resolveSubscriptionForSlot(slot)
        app.settingsStore.saveSnapshot(
            cur.copy(
                selectedSimSlot = slot,
                selectedSubscriptionId = subId
            )
        )
        Toast.makeText(this, "Outgoing SIM set to SIM ${slot + 1}", Toast.LENGTH_SHORT).show()
    }

    private fun resolveBestSubId(slot: Int, existingSubId: Int): Int {
        val resolved = app.smsRouteSender.resolveSubscriptionForSlot(slot)
        return if (resolved != SettingsSnapshot.INVALID_SUBSCRIPTION_ID) resolved else existingSubId
    }

    private fun updateLiveSmsNumberHint(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            tvSmsNumberFeedback.visibility = View.GONE
            return
        }
        val cur = app.settingsStore.loadSnapshot()
        val normalized = PhoneNormalizer.normalizeConfiguredNumber(trimmed, cur.defaultCountryCallingCode)
        tvSmsNumberFeedback.visibility = View.VISIBLE
        if (normalized != null) {
            tvSmsNumberFeedback.text = "Normalized: $normalized"
            tvSmsNumberFeedback.setTextColor(getColor(R.color.success_primary))
        } else {
            tvSmsNumberFeedback.text = "Enter a valid phone number for +${cur.defaultCountryCallingCode}"
            tvSmsNumberFeedback.setTextColor(getColor(R.color.danger_primary))
        }
    }

    private fun saveSmsDestinationInput(silentIfEmpty: Boolean): SettingsSnapshot? {
        val cur = app.settingsStore.loadSnapshot()
        val raw = etSmsDestNumber.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) {
            if (!silentIfEmpty) {
                tvSmsNumberFeedback.text = "Enter a phone number."
                tvSmsNumberFeedback.setTextColor(getColor(R.color.danger_primary))
                tvSmsNumberFeedback.visibility = View.VISIBLE
            }
            return null
        }

        val normalized = PhoneNormalizer.normalizeConfiguredNumber(raw, cur.defaultCountryCallingCode)
        if (normalized == null) {
            tvSmsNumberFeedback.text = "Invalid phone number for +${cur.defaultCountryCallingCode}."
            tvSmsNumberFeedback.setTextColor(getColor(R.color.danger_primary))
            tvSmsNumberFeedback.visibility = View.VISIBLE
            return null
        }

        val subId = resolveBestSubId(cur.selectedSimSlot, cur.selectedSubscriptionId)
        val updated = cur.copy(
            destinationNumber = normalized,
            selectedSubscriptionId = subId
        )
        app.settingsStore.saveSnapshot(updated)
        isUpdatingUi = true
        etSmsDestNumber.setText(normalized)
        isUpdatingUi = false
        updateLiveSmsNumberHint(normalized)
        if (!silentIfEmpty) {
            Toast.makeText(this, "Number saved", Toast.LENGTH_SHORT).show()
        }
        return updated
    }

    private fun saveTelegramInputs(silentIfEmpty: Boolean): SettingsSnapshot? {
        val cur = app.settingsStore.loadSnapshot()
        val typedToken = etTgBotToken.text?.toString()?.trim().orEmpty()
        val finalToken = when {
            typedToken == TOKEN_MASK_PLACEHOLDER -> cur.telegramBotToken
            typedToken.isNotEmpty() -> typedToken
            clearStoredTokenPending -> ""
            else -> cur.telegramBotToken
        }
        val chatId = etTgChatId.text?.toString()?.trim().orEmpty()

        if (silentIfEmpty && (finalToken.isEmpty() || chatId.isEmpty())) return null

        val candidate = cur.copy(
            telegramBotToken = finalToken,
            telegramChatId = chatId
        )
        val validation = SettingsValidator.validate(candidate.copy(telegramEnabled = finalToken.isNotEmpty() || chatId.isNotEmpty()))
        if (!validation.isValid) {
            if (!silentIfEmpty) {
                setTelegramStatusBanner(isError = true, message = validation.errors.first())
            }
            return null
        }

        app.settingsStore.saveSnapshot(candidate)
        clearStoredTokenPending = false
        isUpdatingUi = true
        etTgBotToken.setText(if (finalToken.isNotBlank()) TOKEN_MASK_PLACEHOLDER else "")
        isUpdatingUi = false
        if (!silentIfEmpty) {
            Toast.makeText(this, "Telegram settings saved", Toast.LENGTH_SHORT).show()
        }
        return candidate
    }

    private fun showCountryPickerDialog() {
        val cur = app.settingsStore.loadSnapshot()
        val labels = CountryCatalog.countries.map { it.displayLabel() }.toTypedArray()
        val currentIdx = CountryCatalog.indexOf(cur.defaultCountryIso, cur.defaultCountryCallingCode)

        MaterialAlertDialogBuilder(this)
            .setTitle("Country Code")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val chosen = CountryCatalog.countries[which]
                app.settingsStore.saveSnapshot(
                    cur.copy(
                        defaultCountryCallingCode = chosen.callingCode,
                        defaultCountryIso = chosen.iso
                    )
                )
                tvSetupCountryPill.text = "${chosen.shortLabel()} ▾"
                tvSmsCountryPill.text = "${chosen.shortLabel()} ▾"
                if (currentScreen == Screen.FORWARD_TO_SMS) {
                    updateLiveSmsNumberHint(etSmsDestNumber.text?.toString().orEmpty())
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handleTestSms() {
        val saved = saveSmsDestinationInput(silentIfEmpty = false) ?: return
        btnSmsTest.isEnabled = false
        btnSmsTest.text = "Sending Test SMS..."
        setBannerState(
            banner = llSmsStatusBanner,
            icon = ivSmsStatusIcon,
            text = tvSmsStatusText,
            isError = null,
            message = "Sending synthetic test SMS..."
        )

        app.runUiBackgroundTask {
            val result = app.forwardEngine.sendTestSms(saved)
            uiHandler.post {
                if (isFinishing || isDestroyed) return@post
                btnSmsTest.isEnabled = true
                btnSmsTest.text = "Send Test SMS"
                result.onSuccess { msg ->
                    setBannerState(
                        banner = llSmsStatusBanner,
                        icon = ivSmsStatusIcon,
                        text = tvSmsStatusText,
                        isError = false,
                        message = msg
                    )
                }.onFailure { err ->
                    setBannerState(
                        banner = llSmsStatusBanner,
                        icon = ivSmsStatusIcon,
                        text = tvSmsStatusText,
                        isError = true,
                        message = err.message ?: "Could not send test SMS"
                    )
                }
            }
        }
    }

    private fun handleTestTelegram() {
        val saved = saveTelegramInputs(silentIfEmpty = false) ?: return
        val validation = SettingsValidator.validate(saved.copy(telegramEnabled = true))
        if (!validation.isTelegramRouteValid) {
            setTelegramStatusBanner(isError = true, message = "Enter a valid bot token and group chat ID")
            return
        }

        btnTgTestConnection.isEnabled = false
        btnTgTestConnection.text = "Testing..."
        setTelegramStatusBanner(isError = null, message = "Connecting to Telegram...")

        app.runUiBackgroundTask {
            val result = app.forwardEngine.sendTestTelegram(saved)
            uiHandler.post {
                if (isFinishing || isDestroyed) return@post
                btnTgTestConnection.isEnabled = true
                btnTgTestConnection.text = "Test Connection"
                result.onSuccess {
                    setTelegramStatusBanner(isError = false, message = "Connected to Telegram")
                }.onFailure { err ->
                    setTelegramStatusBanner(isError = true, message = err.message ?: "Connection failed")
                }
            }
        }
    }

    private fun setTelegramStatusBanner(isError: Boolean?, message: String) {
        setBannerState(
            banner = llTgStatusBanner,
            icon = ivTgStatusIcon,
            text = tvTgStatusText,
            isError = isError,
            message = message
        )
    }

    private fun setBannerState(
        banner: LinearLayout,
        icon: ImageView,
        text: TextView,
        isError: Boolean?,
        message: String
    ) {
        when (isError) {
            false -> {
                banner.setBackgroundResource(R.drawable.success_banner_bg)
                icon.setImageResource(R.drawable.ic_check)
                icon.setColorFilter(getColor(R.color.success_primary))
                text.setTextColor(getColor(R.color.success_primary))
            }
            true -> {
                banner.setBackgroundResource(R.drawable.error_banner_bg)
                icon.setImageResource(R.drawable.ic_info)
                icon.setColorFilter(getColor(R.color.danger_primary))
                text.setTextColor(getColor(R.color.danger_primary))
            }
            null -> {
                banner.setBackgroundResource(R.drawable.info_banner_bg)
                icon.setImageResource(R.drawable.ic_info)
                icon.setColorFilter(getColor(R.color.accent_blue))
                text.setTextColor(getColor(R.color.text_primary))
            }
        }
        text.text = message
    }

    // --- S01 App Lock Keypad ---

    private fun onLockDigitPressed(digit: String) {
        if (isVerifyingLockPin || lockPinLen >= PinManager.PIN_LENGTH || digit.length != 1) return
        lockPinChars[lockPinLen] = digit[0]
        lockPinLen++
        updateLockDots()

        if (lockPinLen == PinManager.PIN_LENGTH) {
            val attempt = lockPinChars.copyOf()
            clearLockPinBuffer()
            updateLockDots()
            isVerifyingLockPin = true
            setLockKeypadEnabled(false)
            tvLockError.text = "Verifying..."

            app.runUiBackgroundTask {
                val res = app.pinManager.verifyPin(attempt)
                uiHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    isVerifyingLockPin = false
                    when (res) {
                        is PinVerifyResult.Success -> {
                            rootContainer.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                            app.sessionLockManager.unlock()
                            routeForCurrentSessionState()
                        }
                        is PinVerifyResult.Invalid -> {
                            uiHandler.removeCallbacks(lockCooldownTicker)
                            if (res.cooldownRemainingMs <= 0L) {
                                setLockKeypadEnabled(true)
                                tvLockError.text = formatIdleFailureCopy(res.failedAttempts)
                            } else {
                                uiHandler.post(lockCooldownTicker)
                            }
                        }
                        is PinVerifyResult.LockedOut -> {
                            uiHandler.removeCallbacks(lockCooldownTicker)
                            uiHandler.post(lockCooldownTicker)
                        }
                        is PinVerifyResult.NotConfigured -> {
                            app.sessionLockManager.unlock()
                            routeForCurrentSessionState()
                        }
                    }
                }
            }
        }
    }

    private fun formatIdleFailureCopy(failedAttempts: Int): String {
        if (failedAttempts <= 0) return ""
        return if (failedAttempts <= PinCooldownPolicy.FREE_ATTEMPTS_BEFORE_LOCKOUT) {
            "Incorrect PIN ($failedAttempts of ${PinCooldownPolicy.FREE_ATTEMPTS_BEFORE_LOCKOUT} before cooldown)"
        } else {
            "Failed attempts: $failedAttempts"
        }
    }

    private fun updateLockDots() {
        lockDots.forEachIndexed { index, iv ->
            iv.setImageResource(
                if (index < lockPinLen) R.drawable.pin_dot_lock_filled else R.drawable.pin_dot_lock_empty
            )
        }
    }

    private fun setLockKeypadEnabled(enabled: Boolean) {
        lockKeypadButtons.forEach { it.isEnabled = enabled }
        lockKeyBack.isEnabled = enabled
    }

    private fun confirmDestructiveReset() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Reset App & Erase PIN?")
            .setMessage("This will erase your PIN, encrypted bot token, and forwarding settings, and turn forwarding off.")
            .setPositiveButton("Reset App") { _, _ ->
                app.resetEverything()
                clearSensitiveFields()
                backStack.clear()
                navigateTo(Screen.WELCOME, addToBackStack = false)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // --- S06 App Lock & S07 Step-by-Step Create/Change/Disable PIN ---

    private fun handleAppLockRowClick() {
        val snap = app.settingsStore.loadSnapshot()
        if (!snap.appLockEnabled || !app.pinManager.hasPin()) {
            pinFlowMode = PinFlowMode.CREATE
            navigateTo(Screen.CREATE_CHANGE_PIN, addToBackStack = true)
            return
        }

        val items = arrayOf("Change 6-Digit PIN", "Turn Off App Lock")
        MaterialAlertDialogBuilder(this)
            .setTitle("App Lock")
            .setItems(items) { _, which ->
                if (which == 0) {
                    pinFlowMode = PinFlowMode.CHANGE
                    navigateTo(Screen.CREATE_CHANGE_PIN, addToBackStack = true)
                } else {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Turn Off App Lock?")
                        .setMessage("Enter your current 6-digit PIN to disable App Lock.")
                        .setPositiveButton("Continue") { _, _ ->
                            pinFlowMode = PinFlowMode.DISABLE
                            navigateTo(Screen.CREATE_CHANGE_PIN, addToBackStack = true)
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun resetPinSetupScreen() {
        clearPinSetupBuffers()
        isPinSetupBusy = false
        pinStep = when (pinFlowMode) {
            PinFlowMode.CREATE -> PinStep.ENTER_NEW
            PinFlowMode.CHANGE, PinFlowMode.DISABLE -> PinStep.VERIFY_CURRENT
        }
        renderPinSetupStep()
        if (pinStep == PinStep.VERIFY_CURRENT) {
            uiHandler.post(lockCooldownTicker)
        } else {
            setPinSetupKeypadEnabled(true)
        }
    }

    private fun renderPinSetupStep() {
        updatePinSetupDots()
        tvPinSetupError.text = ""
        when (pinFlowMode) {
            PinFlowMode.CREATE -> {
                tvPinSetupTitle.text = "Set App PIN"
                when (pinStep) {
                    PinStep.ENTER_NEW -> {
                        tvPinSetupStepBadge.text = "Step 1 of 2"
                        tvPinSetupSubtitle.text = "Enter a new 6-digit PIN."
                        btnPinSetupRestart.visibility = View.GONE
                    }
                    PinStep.CONFIRM_NEW -> {
                        tvPinSetupStepBadge.text = "Step 2 of 2"
                        tvPinSetupSubtitle.text = "Re-enter your new 6-digit PIN to confirm."
                        btnPinSetupRestart.visibility = View.VISIBLE
                    }
                    PinStep.VERIFY_CURRENT -> Unit
                }
            }
            PinFlowMode.CHANGE -> {
                tvPinSetupTitle.text = "Change App PIN"
                when (pinStep) {
                    PinStep.VERIFY_CURRENT -> {
                        tvPinSetupStepBadge.text = "Step 1 of 3"
                        tvPinSetupSubtitle.text = "Enter your current 6-digit PIN."
                        btnPinSetupRestart.visibility = View.GONE
                    }
                    PinStep.ENTER_NEW -> {
                        tvPinSetupStepBadge.text = "Step 2 of 3"
                        tvPinSetupSubtitle.text = "Enter your new 6-digit PIN."
                        btnPinSetupRestart.visibility = View.GONE
                    }
                    PinStep.CONFIRM_NEW -> {
                        tvPinSetupStepBadge.text = "Step 3 of 3"
                        tvPinSetupSubtitle.text = "Confirm your new 6-digit PIN."
                        btnPinSetupRestart.visibility = View.VISIBLE
                    }
                }
            }
            PinFlowMode.DISABLE -> {
                tvPinSetupTitle.text = "Turn Off App Lock"
                tvPinSetupStepBadge.text = "Verify PIN"
                tvPinSetupSubtitle.text = "Enter your current 6-digit PIN to turn off App Lock."
                btnPinSetupRestart.visibility = View.GONE
            }
        }
    }

    private fun onPinSetupDigitPressed(digit: String) {
        if (isPinSetupBusy || pinStepLen >= PinManager.PIN_LENGTH || digit.length != 1) return
        tvPinSetupError.text = ""
        pinStepChars[pinStepLen] = digit[0]
        pinStepLen++
        updatePinSetupDots()

        if (pinStepLen == PinManager.PIN_LENGTH) {
            handleCompletedPinStep()
        }
    }

    private fun onPinSetupBackspace() {
        if (isPinSetupBusy) return
        tvPinSetupError.text = ""
        if (pinStepLen > 0) {
            pinStepLen--
            pinStepChars[pinStepLen] = '\u0000'
            updatePinSetupDots()
        }
    }

    private fun handleCompletedPinStep() {
        when (pinStep) {
            PinStep.VERIFY_CURRENT -> {
                val attempt = pinStepChars.copyOf()
                clearPinStepBuffer()
                updatePinSetupDots()
                isPinSetupBusy = true
                setPinSetupKeypadEnabled(false)
                tvPinSetupError.text = "Verifying..."

                app.runUiBackgroundTask {
                    val res = app.pinManager.verifyPin(attempt.copyOf())
                    uiHandler.post {
                        if (isFinishing || isDestroyed) {
                            Arrays.fill(attempt, '\u0000')
                            return@post
                        }
                        isPinSetupBusy = false
                        when (res) {
                            is PinVerifyResult.Success -> {
                                if (pinFlowMode == PinFlowMode.DISABLE) {
                                    Arrays.fill(attempt, '\u0000')
                                    app.disableAppLock()
                                    clearPinSetupBuffers()
                                    Toast.makeText(this, "App Lock turned off", Toast.LENGTH_SHORT).show()
                                    popBackStackOrHome()
                                } else {
                                    System.arraycopy(attempt, 0, pinCurrentChars, 0, PinManager.PIN_LENGTH)
                                    Arrays.fill(attempt, '\u0000')
                                    hasVerifiedCurrentPin = true
                                    pinStep = PinStep.ENTER_NEW
                                    setPinSetupKeypadEnabled(true)
                                    renderPinSetupStep()
                                }
                            }
                            is PinVerifyResult.Invalid -> {
                                Arrays.fill(attempt, '\u0000')
                                uiHandler.removeCallbacks(lockCooldownTicker)
                                if (res.cooldownRemainingMs <= 0L) {
                                    setPinSetupKeypadEnabled(true)
                                    tvPinSetupError.text = formatIdleFailureCopy(res.failedAttempts)
                                } else {
                                    uiHandler.post(lockCooldownTicker)
                                }
                            }
                            is PinVerifyResult.LockedOut -> {
                                Arrays.fill(attempt, '\u0000')
                                uiHandler.removeCallbacks(lockCooldownTicker)
                                uiHandler.post(lockCooldownTicker)
                            }
                            is PinVerifyResult.NotConfigured -> {
                                Arrays.fill(attempt, '\u0000')
                                app.disableAppLock()
                                clearPinSetupBuffers()
                                popBackStackOrHome()
                            }
                        }
                    }
                }
            }
            PinStep.ENTER_NEW -> {
                System.arraycopy(pinStepChars, 0, pinNewChars, 0, PinManager.PIN_LENGTH)
                clearPinStepBuffer()
                pinStep = PinStep.CONFIRM_NEW
                renderPinSetupStep()
            }
            PinStep.CONFIRM_NEW -> {
                val matches = pinStepChars.contentEquals(pinNewChars)
                clearPinStepBuffer()
                if (!matches) {
                    updatePinSetupDots()
                    tvPinSetupError.text = "PINs do not match. Try again."
                    return
                }

                val newPinCopy = pinNewChars.copyOf()
                val currentPinCopy = if (pinFlowMode == PinFlowMode.CHANGE && hasVerifiedCurrentPin) {
                    pinCurrentChars.copyOf()
                } else {
                    null
                }
                isPinSetupBusy = true
                setPinSetupKeypadEnabled(false)
                tvPinSetupError.text = "Saving PIN..."

                app.runUiBackgroundTask {
                    val result: PinVerifyResult = try {
                        if (currentPinCopy != null) {
                            app.pinManager.changePin(currentPinCopy, newPinCopy)
                        } else {
                            app.pinManager.createPin(newPinCopy)
                            PinVerifyResult.Success
                        }
                    } finally {
                        Arrays.fill(newPinCopy, '\u0000')
                        if (currentPinCopy != null) Arrays.fill(currentPinCopy, '\u0000')
                    }

                    uiHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        isPinSetupBusy = false
                        clearPinSetupBuffers()
                        if (result is PinVerifyResult.Success) {
                            val cur = app.settingsStore.loadSnapshot()
                            app.settingsStore.saveSnapshot(cur.copy(appLockEnabled = true))
                            app.sessionLockManager.unlock()
                            val toastMsg = if (pinFlowMode == PinFlowMode.CHANGE) "PIN updated" else "App Lock enabled"
                            Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show()
                            popBackStackOrHome()
                        } else {
                            setPinSetupKeypadEnabled(true)
                            tvPinSetupError.text = "Could not verify current PIN. Please try again."
                            pinStep = PinStep.VERIFY_CURRENT
                            renderPinSetupStep()
                        }
                    }
                }
            }
        }
    }

    private fun updatePinSetupDots() {
        setupDots.forEachIndexed { idx, iv ->
            iv.setImageResource(
                if (idx < pinStepLen) R.drawable.pin_dot_light_filled else R.drawable.pin_dot_light_empty
            )
        }
    }

    private fun setPinSetupKeypadEnabled(enabled: Boolean) {
        setupKeypadButtons.forEach { it.isEnabled = enabled }
        setupKeyBack.isEnabled = enabled
        btnPinSetupRestart.isEnabled = enabled
    }

    // --- S08 Permissions ---

    private fun hasPermission(permission: String): Boolean {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun missingPermissions(): List<String> {
        return REQUIRED_PERMISSIONS.filter { !hasPermission(it) }
    }

    private fun requestMissingPermissions() {
        val missing = missingPermissions()
        if (missing.isEmpty()) {
            Toast.makeText(this, "All permissions granted", Toast.LENGTH_SHORT).show()
            refreshPermissionsScreen()
            return
        }
        requestPermissions(missing.toTypedArray(), REQ_PERMISSIONS)
    }

    private fun openAppDetailsSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
        )
    }

    private fun completeWelcomeAndOpenHome() {
        val current = app.settingsStore.loadSnapshot()
        val resolvedSubId = resolveBestSubId(current.selectedSimSlot, current.selectedSubscriptionId)
        val keepExistingPin = app.pinManager.hasPin()
        app.settingsStore.saveSnapshot(
            current.copy(
                privacyConsentAccepted = true,
                appLockEnabled = keepExistingPin,
                masterEnabled = false,
                smsEnabled = false,
                telegramEnabled = false,
                loopProtectionEnabled = true,
                selectedSubscriptionId = resolvedSubId
            )
        )
        app.sessionLockManager.unlock()
        navigateTo(Screen.HOME, addToBackStack = false)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val anyDenied = grantResults.isEmpty() || grantResults.any { it != PackageManager.PERMISSION_GRANTED }
        if (requestCode == REQ_WELCOME_PERMISSIONS) {
            completeWelcomeAndOpenHome()
            if (anyDenied) {
                showPermissionsGuidanceDialog("Later")
            }
            return
        }
        if (requestCode == REQ_PERMISSIONS) {
            val current = app.settingsStore.loadSnapshot()
            if (current.selectedSubscriptionId == SettingsSnapshot.INVALID_SUBSCRIPTION_ID) {
                val resolved = app.smsRouteSender.resolveSubscriptionForSlot(current.selectedSimSlot)
                if (resolved != SettingsSnapshot.INVALID_SUBSCRIPTION_ID) {
                    app.settingsStore.saveSnapshot(current.copy(selectedSubscriptionId = resolved))
                }
            }
            refreshPermissionsScreen()
            if (anyDenied) {
                showPermissionsGuidanceDialog("Close")
            }
        }
    }

    private fun showPermissionsGuidanceDialog(negativeLabel: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Permissions Needed")
            .setMessage("SMS Forward needs SMS and Phone permissions to receive and forward messages. If Android blocked the prompt for a sideloaded app, open App Info -> ⋮ -> Allow restricted settings, then grant permissions.")
            .setPositiveButton("Open App Permissions") { _, _ -> openAppDetailsSettings() }
            .setNegativeButton(negativeLabel, null)
            .show()
    }

    private fun clearLockPinBuffer() {
        Arrays.fill(lockPinChars, '\u0000')
        lockPinLen = 0
    }

    private fun clearPinStepBuffer() {
        Arrays.fill(pinStepChars, '\u0000')
        pinStepLen = 0
    }

    private fun clearPinSetupBuffers() {
        clearPinStepBuffer()
        Arrays.fill(pinCurrentChars, '\u0000')
        Arrays.fill(pinNewChars, '\u0000')
        hasVerifiedCurrentPin = false
    }

    private fun clearSensitiveFields() {
        clearLockPinBuffer()
        clearPinSetupBuffers()
        etTgBotToken.setText("")
        clearStoredTokenPending = false
    }
}
