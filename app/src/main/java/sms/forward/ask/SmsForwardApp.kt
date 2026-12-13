package sms.forward.ask

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import sms.forward.ask.engine.SmsForwardEngine
import sms.forward.ask.security.KeystoreCrypto
import sms.forward.ask.security.PinManager
import sms.forward.ask.storage.SecureSettingsStore
import sms.forward.ask.storage.StatusStore
import sms.forward.ask.transport.SmsRouteSender
import sms.forward.ask.transport.TelegramSender
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

class SessionLockManager {
    @Volatile
    var isUnlocked: Boolean = false
        private set

    fun unlock() {
        isUnlocked = true
    }

    fun lock() {
        isUnlocked = false
    }
}

class SmsForwardApp : Application() {
    companion object {
        const val BROADCAST_DEADLINE_MS = 8_000L
        private const val UI_PREFS = "ui_theme_prefs"
        private const val KEY_THEME_MODE = "night_mode"
    }

    lateinit var crypto: KeystoreCrypto
        private set
    lateinit var pinManager: PinManager
        private set
    lateinit var settingsStore: SecureSettingsStore
        private set
    lateinit var statusStore: StatusStore
        private set
    lateinit var sessionLockManager: SessionLockManager
        private set
    lateinit var smsRouteSender: SmsRouteSender
        private set
    lateinit var telegramSender: TelegramSender
        private set
    lateinit var forwardEngine: SmsForwardEngine
        private set

    private val workerCounter = AtomicInteger(1)
    private val forwardExecutor = ThreadPoolExecutor(
        2,
        2,
        30L,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(8),
        ThreadFactory { r ->
            Thread(r, "sms-fwd-${workerCounter.getAndIncrement()}").apply { isDaemon = true }
        }
    )

    // Used solely to cancel an active in-flight broadcast attempt at the 8-second deadline.
    private val deadlineExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "sms-fwd-deadline").apply { isDaemon = true }
    }

    // Dedicated single-thread executor for UI background tasks (PIN PBKDF2, manual route tests)
    // so they never contend with incoming SMS broadcast capacity.
    private val uiBackgroundExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "sms-fwd-ui-bg").apply { isDaemon = true }
    }

    private val startedActivities = AtomicInteger(0)

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                sessionLockManager.lock()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        applySavedNightMode()
        crypto = KeystoreCrypto()
        pinManager = PinManager(this, crypto)
        settingsStore = SecureSettingsStore(this, crypto)
        statusStore = StatusStore(this)
        sessionLockManager = SessionLockManager()
        smsRouteSender = SmsRouteSender(this, statusStore)
        telegramSender = TelegramSender()
        forwardEngine = SmsForwardEngine(
            settingsStore = settingsStore,
            statusStore = statusStore,
            smsRouteSender = smsRouteSender,
            telegramSender = telegramSender
        )

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities.incrementAndGet()
            }

            override fun onActivityStopped(activity: Activity) {
                val remaining = startedActivities.decrementAndGet().coerceAtLeast(0)
                if (remaining == 0 && !activity.isChangingConfigurations) {
                    sessionLockManager.lock()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

        registerReceiver(
            screenOffReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            Context.RECEIVER_NOT_EXPORTED
        )
    }

    fun getNightModePreference(): Int {
        val prefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
        return prefs.getInt(KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_NO)
    }

    fun setNightModePreference(nightMode: Int) {
        getSharedPreferences(UI_PREFS, MODE_PRIVATE)
            .edit()
            .putInt(KEY_THEME_MODE, nightMode)
            .apply()
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }

    private fun applySavedNightMode() {
        AppCompatDelegate.setDefaultNightMode(getNightModePreference())
    }

    fun dispatchIncomingSms(
        sender: String,
        body: String,
        receivedAtElapsedMs: Long,
        pendingResult: BroadcastReceiver.PendingResult
    ) {
        val activeConn = AtomicReference<HttpsURLConnection?>(null)
        val futureRef = AtomicReference<Future<*>?>(null)

        val deadlineTask = try {
            val remainingToDeadline = (receivedAtElapsedMs + BROADCAST_DEADLINE_MS) - SystemClock.elapsedRealtime()
            deadlineExecutor.schedule(
                {
                    runCatching { activeConn.getAndSet(null)?.disconnect() }
                    runCatching { futureRef.get()?.cancel(true) }
                },
                remainingToDeadline.coerceAtLeast(1L),
                TimeUnit.MILLISECONDS
            )
        } catch (_: RejectedExecutionException) {
            null
        }

        try {
            val future = forwardExecutor.submit {
                try {
                    val now = SystemClock.elapsedRealtime()
                    if (now >= receivedAtElapsedMs + BROADCAST_DEADLINE_MS) {
                        statusStore.recordTelegramStatus("Skipped: deadline exceeded")
                    } else {
                        forwardEngine.handleIncoming(
                            sender = sender,
                            body = body,
                            receivedAtElapsedMs = receivedAtElapsedMs,
                            activeConnRef = activeConn
                        )
                    }
                } catch (_: Throwable) {
                    // Fail safely without crashing receiver process
                } finally {
                    runCatching { deadlineTask?.cancel(false) }
                    runCatching { activeConn.getAndSet(null)?.disconnect() }
                    pendingResult.finish()
                }
            }
            futureRef.set(future)
        } catch (_: RejectedExecutionException) {
            runCatching { deadlineTask?.cancel(false) }
            statusStore.recordTelegramStatus("Skipped: overload")
            pendingResult.finish()
        }
    }

    fun runUiBackgroundTask(block: () -> Unit) {
        try {
            uiBackgroundExecutor.execute(block)
        } catch (_: RejectedExecutionException) {
            // Executor unavailable during process teardown
        }
    }

    fun disableAppLock() {
        pinManager.clearAll()
        val current = settingsStore.loadSnapshot()
        settingsStore.saveSnapshot(current.copy(appLockEnabled = false))
        sessionLockManager.unlock()
    }

    fun resetEverything() {
        sessionLockManager.lock()
        settingsStore.clear()
        pinManager.clearAll()
        statusStore.clear()
        crypto.deleteKeys()
    }
}
