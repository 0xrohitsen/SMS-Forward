package sms.forward.ask.domain

sealed interface NormalizedSender {
    data class Phone(val e164: String) : NormalizedSender
    data class Alphanumeric(val rawTrimmed: String) : NormalizedSender
    data object Empty : NormalizedSender
}

data class ParsedNumberList(
    val normalized: List<String>,
    val invalidEntries: List<String>
)

object PhoneNormalizer {
    private val ordinaryFormattingRegex = Regex("[\\s\\-().]")
    private val e164Regex = Regex("^\\+[1-9]\\d{6,14}$")
    private val digitsOnlyRegex = Regex("^\\d+$")

    fun normalizeSender(raw: String?, defaultCallingCode: String = "91"): NormalizedSender {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return NormalizedSender.Empty

        // Preserve alphanumeric sender IDs (e.g., AD-HDFCBK) without coercing to numeric
        if (trimmed.any { it.isLetter() }) {
            return NormalizedSender.Alphanumeric(trimmed)
        }

        val stripped = ordinaryFormattingRegex.replace(trimmed, "")
        return toE164(stripped, defaultCallingCode)
            ?.let { NormalizedSender.Phone(it) }
            ?: NormalizedSender.Alphanumeric(trimmed)
    }

    fun normalizeConfiguredNumber(raw: String?, defaultCallingCode: String = "91"): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.any { it.isLetter() }) return null
        val stripped = ordinaryFormattingRegex.replace(trimmed, "")
        return toE164(stripped, defaultCallingCode)
    }

    fun parseConfiguredList(raw: String?, defaultCallingCode: String = "91"): ParsedNumberList {
        val tokens = raw.orEmpty()
            .split(',', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val valid = LinkedHashSet<String>()
        val invalid = mutableListOf<String>()
        for (token in tokens) {
            val normalized = normalizeConfiguredNumber(token, defaultCallingCode)
            if (normalized != null) {
                valid.add(normalized)
            } else {
                invalid.add(token)
            }
        }
        return ParsedNumberList(valid.toList(), invalid)
    }

    private fun toE164(stripped: String, defaultCallingCode: String): String? {
        if (stripped.startsWith("+")) {
            return if (stripped.matches(e164Regex)) stripped else null
        }
        if (!stripped.matches(digitsOnlyRegex)) return null

        val cc = if (CountryCatalog.isSupportedCallingCode(defaultCallingCode)) defaultCallingCode else "91"

        // Strict Indian normalization when default country is India (+91):
        // 10 digits, 91 + 10 digits -> +91XXXXXXXXXX (no suffix-only guessing)
        if (cc == "91") {
            return when {
                stripped.length == 10 -> "+91$stripped"
                stripped.length == 12 && stripped.startsWith("91") -> "+$stripped"
                else -> null
            }
        }

        // General selected-country normalization:
        // Accept national digits (6..12 digits, stripping a single leading trunk '0' if present)
        // or callingCode + national digits.
        val national = if (stripped.startsWith("0") && stripped.length > 6) stripped.drop(1) else stripped
        val candidate = when {
            stripped.startsWith(cc) && stripped.length in 7..15 -> "+$stripped"
            national.length in 6..12 && (cc.length + national.length) in 7..15 -> "+$cc$national"
            else -> return null
        }
        return if (candidate.matches(e164Regex)) candidate else null
    }
}
