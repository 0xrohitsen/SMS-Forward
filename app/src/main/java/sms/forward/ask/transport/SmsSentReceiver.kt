package sms.forward.ask.transport

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import sms.forward.ask.SmsForwardApp

class SmsSentReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ATTEMPT_ID = "attempt_id"
        const val EXTRA_PART_INDEX = "part_index"
        const val EXTRA_TOTAL_PARTS = "total_parts"

        private data class AttemptTracker(
            val totalParts: Int,
            var completedParts: Int = 0,
            var anyFailure: Boolean = false
        )

        private val lock = Any()
        private val trackers = object : LinkedHashMap<Int, AttemptTracker>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, AttemptTracker>?): Boolean {
                return size > 32
            }
        }

        fun registerAttempt(attemptId: Int, totalParts: Int) {
            synchronized(lock) {
                trackers[attemptId] = AttemptTracker(totalParts = totalParts.coerceAtLeast(1))
            }
        }
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val attemptId = intent.getIntExtra(EXTRA_ATTEMPT_ID, -1)
        val totalParts = intent.getIntExtra(EXTRA_TOTAL_PARTS, 1).coerceAtLeast(1)
        if (attemptId < 0) return

        val isOk = resultCode == Activity.RESULT_OK
        var finishedWithFailure: Boolean? = null

        synchronized(lock) {
            val tracker = trackers.getOrPut(attemptId) { AttemptTracker(totalParts) }
            tracker.completedParts += 1
            if (!isOk) tracker.anyFailure = true
            if (tracker.completedParts >= tracker.totalParts) {
                finishedWithFailure = tracker.anyFailure
                trackers.remove(attemptId)
            }
        }

        val finalFailed = finishedWithFailure ?: return
        val statusStore = (context.applicationContext as? SmsForwardApp)?.statusStore ?: return
        if (finalFailed) {
            statusStore.recordSmsStatus("SMS failed: Carrier/radio error")
        } else {
            statusStore.recordSmsStatus("SMS accepted by carrier")
        }
    }
}
