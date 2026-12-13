package sms.forward.ask.engine

import android.os.SystemClock
import sms.forward.ask.SmsForwardApp
import sms.forward.ask.domain.LoopProtection
import sms.forward.ask.domain.MessageFormatter
import sms.forward.ask.domain.PhoneNormalizer
import sms.forward.ask.domain.SettingsSnapshot
import sms.forward.ask.domain.SettingsValidator
import sms.forward.ask.storage.SecureSettingsStore
import sms.forward.ask.storage.StatusStore
import sms.forward.ask.transport.SmsRouteSender
import sms.forward.ask.transport.TelegramSender
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

class SmsForwardEngine(
    private val settingsStore: SecureSettingsStore,
    private val statusStore: StatusStore,
    private val smsRouteSender: SmsRouteSender,
    private val telegramSender: TelegramSender
) {
    fun handleIncoming(
        sender: String,
        body: String,
        receivedAtElapsedMs: Long,
        activeConnRef: AtomicReference<HttpsURLConnection?>
    ) {
        val deadlineElapsedMs = receivedAtElapsedMs + SmsForwardApp.BROADCAST_DEADLINE_MS
        val snapshot = settingsStore.loadSnapshot()
        if (!snapshot.masterEnabled) return

        val validation = SettingsValidator.validate(snapshot)
        val smsActive = snapshot.smsEnabled && validation.isSmsRouteValid
        val telegramActive = snapshot.telegramEnabled && validation.isTelegramRouteValid
        if (!smsActive && !telegramActive) return

        val normalizedSender = PhoneNormalizer.normalizeSender(sender, snapshot.defaultCountryCallingCode)
        if (LoopProtection.shouldSuppress(snapshot, normalizedSender)) {
            return
        }

        val formattedText = MessageFormatter.formatForwardText(sender, body)

        if (smsActive && SystemClock.elapsedRealtime() < deadlineElapsedMs) {
            runCatching {
                smsRouteSender.send(snapshot, formattedText, isTest = false)
            }
        }

        if (telegramActive) {
            val remainingMs = deadlineElapsedMs - SystemClock.elapsedRealtime()
            if (remainingMs <= 0L) {
                statusStore.recordTelegramStatus("Telegram failed: Deadline exceeded")
                return
            }

            val tgResult = telegramSender.send(
                botToken = snapshot.telegramBotToken,
                chatId = snapshot.telegramChatId,
                formattedText = formattedText,
                deadlineProviderMs = { deadlineElapsedMs - SystemClock.elapsedRealtime() },
                activeConnRef = activeConnRef
            )
            tgResult.onSuccess {
                statusStore.recordTelegramStatus(it)
            }.onFailure { err ->
                statusStore.recordTelegramStatus(err.message ?: "Telegram failed")
            }
        }
    }

    fun sendTestSms(snapshot: SettingsSnapshot): Result<String> {
        val text = MessageFormatter.formatForwardText(
            sender = "SMS-FORWARD-TEST",
            body = "Synthetic test SMS from SMS Forward (no sensitive data)."
        )
        return smsRouteSender.send(snapshot, text, isTest = true)
    }

    fun sendTestTelegram(snapshot: SettingsSnapshot): Result<String> {
        val text = MessageFormatter.formatForwardText(
            sender = "SMS-FORWARD-TEST",
            body = "Synthetic test message from SMS Forward (no sensitive data)."
        )
        val deadlineElapsedMs = SystemClock.elapsedRealtime() + SmsForwardApp.BROADCAST_DEADLINE_MS
        val connRef = AtomicReference<HttpsURLConnection?>(null)
        val result = telegramSender.send(
            botToken = snapshot.telegramBotToken,
            chatId = snapshot.telegramChatId,
            formattedText = text,
            deadlineProviderMs = { deadlineElapsedMs - SystemClock.elapsedRealtime() },
            activeConnRef = connRef
        )
        result.onSuccess {
            statusStore.recordTelegramStatus("Test $it")
        }.onFailure { err ->
            statusStore.recordTelegramStatus("Test ${err.message ?: "Telegram failed"}")
        }
        return result
    }
}
