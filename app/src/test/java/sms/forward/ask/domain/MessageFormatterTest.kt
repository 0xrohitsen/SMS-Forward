package sms.forward.ask.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageFormatterTest {

    @Test
    fun `formatForwardText matches Fwd from sender format without device name`() {
        val body = "984138 is the OTP for Trxn. of INR 8000.00 at TEST MERCHANT."
        val text = MessageFormatter.formatForwardText("VM-SBICRD-T", body)
        assertEquals("Fwd from VM-SBICRD-T:\n$body", text)
    }

    @Test
    fun `splitForTelegram splits oversized message within bounds`() {
        val longBody = "Word ".repeat(1100)
        val res = MessageFormatter.splitForTelegram(longBody, maxChars = 4000, maxParts = 4)
        assertTrue(res is TelegramSplitResult.Parts)
        val parts = (res as TelegramSplitResult.Parts).chunks
        assertEquals(2, parts.size)
        assertTrue(parts.all { it.length <= 4000 })
        assertEquals(longBody, parts.joinToString(""))
    }

    @Test
    fun `splitForTelegram fails explicitly if message exceeds max parts`() {
        val huge = "A".repeat(20_000)
        val res = MessageFormatter.splitForTelegram(huge, maxChars = 4000, maxParts = 4)
        assertEquals(TelegramSplitResult.ExceedsBound, res)
    }
}
