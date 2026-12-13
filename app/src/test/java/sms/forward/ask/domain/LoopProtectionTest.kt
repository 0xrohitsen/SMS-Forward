package sms.forward.ask.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopProtectionTest {

    @Test
    fun `forward destination number formats are suppressed when loop protection is on`() {
        val snapshot = SettingsSnapshot(
            masterEnabled = true,
            defaultCountryCallingCode = "91",
            smsEnabled = true,
            destinationNumber = "+919000000002",
            selectedSimSlot = 0,
            loopProtectionEnabled = true
        )

        assertTrue(
            LoopProtection.shouldSuppress(
                snapshot,
                PhoneNormalizer.normalizeSender("+919000000002", "91")
            )
        )
        assertTrue(
            LoopProtection.shouldSuppress(
                snapshot,
                PhoneNormalizer.normalizeSender("919000000002", "91")
            )
        )
        assertTrue(
            LoopProtection.shouldSuppress(
                snapshot,
                PhoneNormalizer.normalizeSender("9000000002", "91")
            )
        )
        assertFalse(
            LoopProtection.shouldSuppress(
                snapshot,
                PhoneNormalizer.normalizeSender("9000000009", "91")
            )
        )
        assertFalse(
            LoopProtection.shouldSuppress(
                snapshot,
                PhoneNormalizer.normalizeSender("VM-SBICRD-T", "91")
            )
        )
    }

    @Test
    fun `disabling loop protection allows destination number`() {
        val snapshot = SettingsSnapshot(
            masterEnabled = true,
            defaultCountryCallingCode = "91",
            destinationNumber = "+919000000002",
            loopProtectionEnabled = false
        )

        assertFalse(
            LoopProtection.shouldSuppress(
                snapshot,
                PhoneNormalizer.normalizeSender("9000000002", "91")
            )
        )
    }
}
