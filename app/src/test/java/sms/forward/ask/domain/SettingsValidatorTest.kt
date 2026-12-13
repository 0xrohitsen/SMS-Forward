package sms.forward.ask.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsValidatorTest {

    @Test
    fun `master enabled fails when no route is enabled and valid`() {
        val res = SettingsValidator.validate(
            SettingsSnapshot(
                masterEnabled = true,
                smsEnabled = false,
                telegramEnabled = false
            )
        )
        assertFalse(res.isValid)
    }

    @Test
    fun `validates SMS only and Telegram only configurations`() {
        val smsOnly = SettingsValidator.validate(
            SettingsSnapshot(
                masterEnabled = true,
                smsEnabled = true,
                destinationNumber = "+919000000002",
                selectedSimSlot = 1
            )
        )
        assertTrue(smsOnly.isValid)
        assertTrue(smsOnly.isSmsRouteValid)

        val tgOnly = SettingsValidator.validate(
            SettingsSnapshot(
                masterEnabled = true,
                telegramEnabled = true,
                telegramBotToken = "12345678:ABCdefGHIjklMNOpqrSTUvwxYZ123456",
                telegramChatId = "-1001234567890"
            )
        )
        assertTrue(tgOnly.isValid)
        assertTrue(tgOnly.isTelegramRouteValid)
    }

    @Test
    fun `rejects invalid bot token and invalid chat id`() {
        val res = SettingsValidator.validate(
            SettingsSnapshot(
                masterEnabled = true,
                telegramEnabled = true,
                telegramBotToken = "not-a-token",
                telegramChatId = "abc"
            )
        )
        assertFalse(res.isValid)
        assertFalse(res.isTelegramRouteValid)
    }
}
