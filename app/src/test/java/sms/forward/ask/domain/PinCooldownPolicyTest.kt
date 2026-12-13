package sms.forward.ask.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PinCooldownPolicyTest {

    @Test
    fun `five wrong attempts trigger 30s escalating cooldown`() {
        var state = PinAttemptState()
        repeat(4) { i ->
            state = PinCooldownPolicy.recordFailure(state, nowElapsedMs = (i + 1) * 1000L, currentBootCount = 1)
            assertEquals(0L, state.cooldownRemainingMs)
        }
        state = PinCooldownPolicy.recordFailure(state, nowElapsedMs = 5000L, currentBootCount = 1)
        assertEquals(5, state.failedAttempts)
        assertEquals(30_000L, state.cooldownRemainingMs)

        // 6th failure escalates to 60s
        state = PinCooldownPolicy.recordFailure(state, nowElapsedMs = 36_000L, currentBootCount = 1)
        assertEquals(6, state.failedAttempts)
        assertEquals(60_000L, state.cooldownRemainingMs)
    }

    @Test
    fun `cooldown counts down monotonically within same boot and freezes conservatively across reboot`() {
        var state = PinAttemptState(
            failedAttempts = 5,
            cooldownRemainingMs = 30_000L,
            lastElapsedMs = 10_000L,
            lastBootCount = 3
        )

        // Same boot, 12s elapsed -> 18s remaining
        state = PinCooldownPolicy.refreshState(state, nowElapsedMs = 22_000L, currentBootCount = 3)
        assertEquals(18_000L, state.cooldownRemainingMs)

        // Reboot detected (bootCount changed to 4, elapsed reset to 2000ms) -> preserves 18s conservatively
        state = PinCooldownPolicy.refreshState(state, nowElapsedMs = 2_000L, currentBootCount = 4)
        assertEquals(18_000L, state.cooldownRemainingMs)

        // Post-reboot 18s elapses -> unlocks
        state = PinCooldownPolicy.refreshState(state, nowElapsedMs = 20_000L, currentBootCount = 4)
        assertEquals(0L, state.cooldownRemainingMs)
    }
}
