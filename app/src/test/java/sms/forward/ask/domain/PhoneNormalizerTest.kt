package sms.forward.ask.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneNormalizerTest {

    @Test
    fun `indian formats normalize identically to E164`() {
        val expected = NormalizedSender.Phone("+919000000001")
        assertEquals(expected, PhoneNormalizer.normalizeSender("9000000001", "91"))
        assertEquals(expected, PhoneNormalizer.normalizeSender("919000000001", "91"))
        assertEquals(expected, PhoneNormalizer.normalizeSender("+919000000001", "91"))
        assertEquals(expected, PhoneNormalizer.normalizeSender("+91 90000-00001", "91"))
        assertEquals(expected, PhoneNormalizer.normalizeSender("(91) 90000.00001", "91"))
    }

    @Test
    fun `alphanumeric sender IDs are preserved and never matched as phone numbers`() {
        assertEquals(
            NormalizedSender.Alphanumeric("AD-HDFCBK"),
            PhoneNormalizer.normalizeSender("AD-HDFCBK", "91")
        )
        assertEquals(
            NormalizedSender.Alphanumeric("VK-ICICIB"),
            PhoneNormalizer.normalizeSender("  VK-ICICIB  ", "91")
        )
        assertNull(PhoneNormalizer.normalizeConfiguredNumber("AD-HDFCBK", "91"))
    }

    @Test
    fun `no suffix only matching for short or mismatched numbers`() {
        assertEquals(
            NormalizedSender.Alphanumeric("00000001"),
            PhoneNormalizer.normalizeSender("00000001", "91")
        )
        assertNull(PhoneNormalizer.normalizeConfiguredNumber("00000001", "91"))
        assertEquals(
            NormalizedSender.Phone("+19000000001"),
            PhoneNormalizer.normalizeSender("+19000000001", "91")
        )
    }

    @Test
    fun `chosen non-India country normalizes local and international numbers`() {
        // US (+1)
        assertEquals("+15550100001", PhoneNormalizer.normalizeConfiguredNumber("555-010-0001", "1"))
        assertEquals("+15550100001", PhoneNormalizer.normalizeConfiguredNumber("15550100001", "1"))
        // UK (+44) with trunk 0
        assertEquals("+447700900001", PhoneNormalizer.normalizeConfiguredNumber("07700 900001", "44"))
        // Explicit +E164 always accepted regardless of chosen default country
        assertEquals("+971500000001", PhoneNormalizer.normalizeConfiguredNumber("+971500000001", "1"))
    }

    @Test
    fun `parseConfiguredList handles valid and invalid tokens`() {
        val parsed = PhoneNormalizer.parseConfiguredList("9000000001, +91 90000-00002\nbad-entry", "91")
        assertEquals(listOf("+919000000001", "+919000000002"), parsed.normalized)
        assertEquals(listOf("bad-entry"), parsed.invalidEntries)
    }
}
