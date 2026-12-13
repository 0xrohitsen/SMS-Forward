package sms.forward.ask.domain

data class PinAttemptState(
    val failedAttempts: Int = 0,
    val cooldownRemainingMs: Long = 0L,
    val lastElapsedMs: Long = 0L,
    val lastBootCount: Int = -1
)

/**
 * Pure monotonic cooldown policy:
 * - Only subtracts elapsed monotonic time within the same boot session (bootCount unchanged and nowElapsed >= lastElapsed).
 * - Never relies on wall-clock time so clock forward/backward manipulation cannot bypass cooldown.
 * - Across reboots, remaining cooldown is preserved conservatively and continues counting down post-boot.
 */
object PinCooldownPolicy {
    const val FREE_ATTEMPTS_BEFORE_LOCKOUT = 4

    fun cooldownForFailureCount(failedAttempts: Int): Long {
        if (failedAttempts <= FREE_ATTEMPTS_BEFORE_LOCKOUT) return 0L
        return when (failedAttempts) {
            5 -> 30_000L
            6 -> 60_000L
            7 -> 120_000L
            8 -> 300_000L
            else -> 600_000L
        }
    }

    fun refreshState(
        state: PinAttemptState,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): PinAttemptState {
        if (state.cooldownRemainingMs <= 0L) {
            return state.copy(
                cooldownRemainingMs = 0L,
                lastElapsedMs = nowElapsedMs,
                lastBootCount = currentBootCount
            )
        }

        val sameBoot = state.lastBootCount >= 0 &&
            currentBootCount == state.lastBootCount &&
            nowElapsedMs >= state.lastElapsedMs

        val updatedRemaining = if (sameBoot) {
            val delta = nowElapsedMs - state.lastElapsedMs
            (state.cooldownRemainingMs - delta).coerceAtLeast(0L)
        } else {
            // Reboot or monotonic reset: preserve remaining cooldown conservatively
            state.cooldownRemainingMs
        }

        return state.copy(
            cooldownRemainingMs = updatedRemaining,
            lastElapsedMs = nowElapsedMs,
            lastBootCount = currentBootCount
        )
    }

    fun recordFailure(
        state: PinAttemptState,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): PinAttemptState {
        val refreshed = refreshState(state, nowElapsedMs, currentBootCount)
        val newFailures = refreshed.failedAttempts + 1
        val newCooldown = maxOf(refreshed.cooldownRemainingMs, cooldownForFailureCount(newFailures))
        return PinAttemptState(
            failedAttempts = newFailures,
            cooldownRemainingMs = newCooldown,
            lastElapsedMs = nowElapsedMs,
            lastBootCount = currentBootCount
        )
    }

    fun resetOnSuccess(nowElapsedMs: Long, currentBootCount: Int): PinAttemptState {
        return PinAttemptState(
            failedAttempts = 0,
            cooldownRemainingMs = 0L,
            lastElapsedMs = nowElapsedMs,
            lastBootCount = currentBootCount
        )
    }
}
