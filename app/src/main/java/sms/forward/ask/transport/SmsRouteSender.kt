package sms.forward.ask.transport

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import sms.forward.ask.domain.SettingsSnapshot
import sms.forward.ask.storage.StatusStore
import java.util.concurrent.atomic.AtomicInteger

data class SimOption(
    val subscriptionId: Int,
    val slotIndex: Int,
    val slotNumber: Int
)

class SmsRouteSender(
    private val context: Context,
    private val statusStore: StatusStore
) {
    companion object {
        private val attemptSequence = AtomicInteger(1)
    }

    fun getActiveSims(): List<SimOption> {
        if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val subManager = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        val list = runCatching { subManager.activeSubscriptionInfoList }.getOrNull().orEmpty()
        return list
            .sortedBy { it.simSlotIndex }
            .map { info ->
                val slotIdx = info.simSlotIndex
                val slotNum = if (slotIdx >= 0) slotIdx + 1 else 0
                SimOption(
                    subscriptionId = info.subscriptionId,
                    slotIndex = slotIdx,
                    slotNumber = slotNum
                )
            }
    }

    fun resolveSubscriptionForSlot(slotIndex: Int): Int {
        return getActiveSims()
            .firstOrNull { it.slotIndex == slotIndex }
            ?.subscriptionId
            ?: SettingsSnapshot.INVALID_SUBSCRIPTION_ID
    }

    fun send(
        snapshot: SettingsSnapshot,
        formattedText: String,
        isTest: Boolean = false
    ): Result<String> {
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED
        ) {
            val msg = "SMS failed: Missing SMS or Phone permission"
            statusStore.recordSmsStatus(msg)
            return Result.failure(IllegalStateException(msg))
        }

        if (snapshot.destinationNumber.isBlank() || snapshot.selectedSimSlot !in 0..1) {
            val msg = "SMS failed: Destination or SIM not configured"
            statusStore.recordSmsStatus(msg)
            return Result.failure(IllegalStateException(msg))
        }

        // Refresh active subscriptions at send time; fail closed if selected SIM is missing or swapped.
        val activeSims = getActiveSims()
        val selectedSim = if (snapshot.selectedSubscriptionId != SettingsSnapshot.INVALID_SUBSCRIPTION_ID) {
            activeSims.firstOrNull {
                it.subscriptionId == snapshot.selectedSubscriptionId &&
                    it.slotIndex == snapshot.selectedSimSlot
            }
        } else {
            activeSims.firstOrNull { it.slotIndex == snapshot.selectedSimSlot }
        }

        if (selectedSim == null) {
            val msg = "SMS failed: SIM ${snapshot.selectedSimSlot + 1} unavailable or changed"
            statusStore.recordSmsStatus(msg)
            return Result.failure(IllegalStateException(msg))
        }

        return try {
            val baseSmsManager = context.getSystemService(SmsManager::class.java)
                ?: throw IllegalStateException("SmsManager unavailable")
            val smsManager = baseSmsManager.createForSubscriptionId(selectedSim.subscriptionId)

            val parts = smsManager.divideMessage(formattedText)
            if (parts.isNullOrEmpty()) {
                val msg = "SMS failed: Empty message payload"
                statusStore.recordSmsStatus(msg)
                return Result.failure(IllegalStateException(msg))
            }

            val attemptId = attemptSequence.getAndIncrement()
            val totalParts = parts.size
            val sentIntents = ArrayList<PendingIntent>(totalParts)
            for (index in 0 until totalParts) {
                val intent = Intent(context, SmsSentReceiver::class.java).apply {
                    setPackage(context.packageName)
                    putExtra(SmsSentReceiver.EXTRA_ATTEMPT_ID, attemptId)
                    putExtra(SmsSentReceiver.EXTRA_PART_INDEX, index)
                    putExtra(SmsSentReceiver.EXTRA_TOTAL_PARTS, totalParts)
                }
                val requestCode = (attemptId shl 6) xor index
                sentIntents.add(
                    PendingIntent.getBroadcast(
                        context,
                        requestCode,
                        intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
                    )
                )
            }

            SmsSentReceiver.registerAttempt(attemptId, totalParts)

            if (totalParts == 1) {
                smsManager.sendTextMessage(
                    snapshot.destinationNumber,
                    null,
                    parts[0],
                    sentIntents[0],
                    null
                )
            } else {
                smsManager.sendMultipartTextMessage(
                    snapshot.destinationNumber,
                    null,
                    parts,
                    sentIntents,
                    null
                )
            }

            val prefix = if (isTest) "Test SMS queued" else "SMS queued"
            val msg = "$prefix (SIM ${selectedSim.slotNumber})"
            statusStore.recordSmsStatus(msg)
            Result.success(msg)
        } catch (_: Throwable) {
            val msg = "SMS failed: Send error"
            statusStore.recordSmsStatus(msg)
            Result.failure(IllegalStateException(msg))
        }
    }
}
