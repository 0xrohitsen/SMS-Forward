package sms.forward.ask.storage

import android.content.Context
import org.json.JSONObject
import sms.forward.ask.domain.SettingsSnapshot
import sms.forward.ask.security.KeystoreCrypto
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

class SecureSettingsStore(
    private val context: Context,
    private val crypto: KeystoreCrypto
) {
    companion object {
        private const val CONFIG_FILE = "config.enc"
    }

    private val rwLock = ReentrantReadWriteLock()

    private fun configFile(): File = File(context.filesDir, CONFIG_FILE)

    fun loadSnapshot(): SettingsSnapshot = rwLock.read {
        val file = configFile()
        if (!file.exists()) return SettingsSnapshot()

        return runCatching {
            val plain = crypto.decrypt(file.readBytes())
            val json = JSONObject(String(plain, StandardCharsets.UTF_8))
            SettingsSnapshot(
                privacyConsentAccepted = json.optBoolean("privacyConsentAccepted", false),
                appLockEnabled = json.optBoolean("appLockEnabled", false),
                masterEnabled = json.optBoolean("masterEnabled", false),
                defaultCountryCallingCode = json.optString("defaultCountryCallingCode", "91"),
                defaultCountryIso = json.optString("defaultCountryIso", ""),
                smsEnabled = json.optBoolean("smsEnabled", false),
                destinationNumber = json.optString("destinationNumber", ""),
                selectedSimSlot = json.optInt("selectedSimSlot", 0),
                selectedSubscriptionId = json.optInt("selectedSubscriptionId", SettingsSnapshot.INVALID_SUBSCRIPTION_ID),
                telegramEnabled = json.optBoolean("telegramEnabled", false),
                telegramBotToken = json.optString("telegramBotToken", ""),
                telegramChatId = json.optString("telegramChatId", ""),
                loopProtectionEnabled = json.optBoolean("loopProtectionEnabled", true)
            )
        }.getOrElse {
            SettingsSnapshot(masterEnabled = false)
        }
    }

    fun saveSnapshot(snapshot: SettingsSnapshot) = rwLock.write {
        val json = JSONObject().apply {
            put("privacyConsentAccepted", snapshot.privacyConsentAccepted)
            put("appLockEnabled", snapshot.appLockEnabled)
            put("masterEnabled", snapshot.masterEnabled)
            put("defaultCountryCallingCode", snapshot.defaultCountryCallingCode)
            put("defaultCountryIso", snapshot.defaultCountryIso)
            put("smsEnabled", snapshot.smsEnabled)
            put("destinationNumber", snapshot.destinationNumber)
            put("selectedSimSlot", snapshot.selectedSimSlot)
            put("selectedSubscriptionId", snapshot.selectedSubscriptionId)
            put("telegramEnabled", snapshot.telegramEnabled)
            put("telegramBotToken", snapshot.telegramBotToken)
            put("telegramChatId", snapshot.telegramChatId)
            put("loopProtectionEnabled", snapshot.loopProtectionEnabled)
        }
        val encrypted = crypto.encrypt(json.toString().toByteArray(StandardCharsets.UTF_8))
        AtomicFileHelper.writeAtomic(configFile(), encrypted)
    }

    fun clear() = rwLock.write {
        runCatching { configFile().delete() }
        runCatching { File(context.filesDir, "$CONFIG_FILE.tmp").delete() }
    }
}
