package sms.forward.ask.storage

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GenericStatusSnapshot(
    val lastSmsStatus: String,
    val lastTelegramStatus: String
)

/**
 * Stores strictly generic status lines (no SMS bodies, senders, destinations, or credentials).
 */
class StatusStore(context: Context) {
    companion object {
        private const val PREFS_NAME = "generic_status_prefs"
        private const val KEY_LAST_SMS = "last_sms_status"
        private const val KEY_LAST_TELEGRAM = "last_telegram_status"
        private const val DEFAULT_STATUS = "—"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun recordSmsStatus(summary: String) {
        prefs.edit().putString(KEY_LAST_SMS, "$summary (${timestamp()})").apply()
    }

    fun recordTelegramStatus(summary: String) {
        prefs.edit().putString(KEY_LAST_TELEGRAM, "$summary (${timestamp()})").apply()
    }

    fun load(): GenericStatusSnapshot {
        return GenericStatusSnapshot(
            lastSmsStatus = prefs.getString(KEY_LAST_SMS, DEFAULT_STATUS) ?: DEFAULT_STATUS,
            lastTelegramStatus = prefs.getString(KEY_LAST_TELEGRAM, DEFAULT_STATUS) ?: DEFAULT_STATUS
        )
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun timestamp(): String {
        return SimpleDateFormat("HH:mm", Locale.US).format(Date())
    }
}
