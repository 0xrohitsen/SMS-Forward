package sms.forward.ask.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Telephony
import sms.forward.ask.SmsForwardApp

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val pendingResult = goAsync() ?: return
        val receivedAtElapsedMs = SystemClock.elapsedRealtime()

        try {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            if (messages.isNullOrEmpty()) {
                pendingResult.finish()
                return
            }

            var sender = ""
            val bodyBuilder = StringBuilder()
            for (sms in messages) {
                if (sms == null) continue
                if (sender.isEmpty()) {
                    sender = (sms.originatingAddress ?: sms.displayOriginatingAddress ?: "").trim()
                }
                val partBody = sms.messageBody ?: sms.displayMessageBody ?: ""
                bodyBuilder.append(partBody)
            }

            val body = bodyBuilder.toString()
            if (sender.isEmpty() && body.isEmpty()) {
                pendingResult.finish()
                return
            }

            val app = context.applicationContext as? SmsForwardApp
            if (app == null) {
                pendingResult.finish()
                return
            }

            app.dispatchIncomingSms(
                sender = sender,
                body = body,
                receivedAtElapsedMs = receivedAtElapsedMs,
                pendingResult = pendingResult
            )
        } catch (_: Throwable) {
            pendingResult.finish()
        }
    }
}
