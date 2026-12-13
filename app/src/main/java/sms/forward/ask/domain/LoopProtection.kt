package sms.forward.ask.domain

object LoopProtection {

    /**
     * Suppresses incoming SMS from the configured forward destination number
     * (normalized in E.164 for the selected country) when loopProtectionEnabled is true.
     */
    fun shouldSuppress(snapshot: SettingsSnapshot, sender: NormalizedSender): Boolean {
        if (!snapshot.loopProtectionEnabled) return false
        val normalizedDest = PhoneNormalizer.normalizeConfiguredNumber(
            snapshot.destinationNumber,
            snapshot.defaultCountryCallingCode
        ) ?: return false

        return when (sender) {
            is NormalizedSender.Phone -> sender.e164 == normalizedDest
            is NormalizedSender.Alphanumeric, NormalizedSender.Empty -> false
        }
    }
}
