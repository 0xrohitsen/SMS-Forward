package sms.forward.ask.domain

data class SettingsSnapshot(
    val privacyConsentAccepted: Boolean = false,
    val appLockEnabled: Boolean = false,
    val masterEnabled: Boolean = false,
    val defaultCountryCallingCode: String = "91",
    val defaultCountryIso: String = "",
    val smsEnabled: Boolean = false,
    val destinationNumber: String = "",
    val selectedSimSlot: Int = 0,
    val selectedSubscriptionId: Int = INVALID_SUBSCRIPTION_ID,
    val telegramEnabled: Boolean = false,
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val loopProtectionEnabled: Boolean = true
) {
    companion object {
        const val INVALID_SUBSCRIPTION_ID = -1
    }
}

data class SettingsValidationResult(
    val isSmsRouteValid: Boolean,
    val isTelegramRouteValid: Boolean,
    val errors: List<String>
) {
    val isValid: Boolean get() = errors.isEmpty()
}

object SettingsValidator {
    private val botTokenRegex = Regex("^\\d{6,15}:[A-Za-z0-9_-]{25,64}$")
    private val chatIdRegex = Regex("^-?\\d{5,20}$")

    fun validate(snapshot: SettingsSnapshot): SettingsValidationResult {
        val errors = mutableListOf<String>()
        val cc = snapshot.defaultCountryCallingCode

        if (!CountryCatalog.isSupportedCallingCode(cc)) {
            errors.add("Invalid default country calling code.")
        }

        val normalizedDest = PhoneNormalizer.normalizeConfiguredNumber(snapshot.destinationNumber, cc)
        val isSmsConfigValid = normalizedDest != null && snapshot.selectedSimSlot in 0..1

        if (snapshot.smsEnabled) {
            if (normalizedDest == null) {
                errors.add("SMS route requires a valid destination phone number.")
            }
            if (snapshot.selectedSimSlot !in 0..1) {
                errors.add("SMS route requires selecting SIM 1 or SIM 2.")
            }
        } else if (snapshot.destinationNumber.isNotBlank() && normalizedDest == null) {
            errors.add("Destination phone number format is invalid.")
        }

        val cleanToken = snapshot.telegramBotToken.trim()
        val cleanChatId = snapshot.telegramChatId.trim()
        val isTelegramConfigValid = cleanToken.matches(botTokenRegex) && cleanChatId.matches(chatIdRegex)

        if (snapshot.telegramEnabled) {
            if (!cleanToken.matches(botTokenRegex)) {
                errors.add("Telegram route requires a valid BotFather token.")
            }
            if (!cleanChatId.matches(chatIdRegex)) {
                errors.add("Telegram route requires a valid numeric group chat ID (e.g. -100...).")
            }
        } else {
            if (cleanToken.isNotEmpty() && !cleanToken.matches(botTokenRegex)) {
                errors.add("Telegram bot token format is invalid.")
            }
            if (cleanChatId.isNotEmpty() && !cleanChatId.matches(chatIdRegex)) {
                errors.add("Telegram group chat ID must be numeric (e.g. -100...).")
            }
        }

        val smsReady = snapshot.smsEnabled && isSmsConfigValid
        val telegramReady = snapshot.telegramEnabled && isTelegramConfigValid
        if (snapshot.masterEnabled && !smsReady && !telegramReady) {
            errors.add("Master forwarding requires at least one enabled and valid route (SMS or Telegram).")
        }

        return SettingsValidationResult(
            isSmsRouteValid = isSmsConfigValid,
            isTelegramRouteValid = isTelegramConfigValid,
            errors = errors
        )
    }
}
