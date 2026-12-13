package sms.forward.ask.domain

data class CountryOption(
    val iso: String,
    val flag: String,
    val name: String,
    val callingCode: String
) {
    fun displayLabel(): String = "$flag $name (+$callingCode)"
    fun shortLabel(): String = "$flag +$callingCode"
}

object CountryCatalog {
    val countries: List<CountryOption> = listOf(
        CountryOption("IN", "🇮🇳", "India", "91"),
        CountryOption("AE", "🇦🇪", "UAE", "971"),
        CountryOption("AU", "🇦🇺", "Australia", "61"),
        CountryOption("BD", "🇧🇩", "Bangladesh", "880"),
        CountryOption("CA", "🇨🇦", "Canada", "1"),
        CountryOption("CN", "🇨🇳", "China", "86"),
        CountryOption("DE", "🇩🇪", "Germany", "49"),
        CountryOption("FR", "🇫🇷", "France", "33"),
        CountryOption("GB", "🇬🇧", "United Kingdom", "44"),
        CountryOption("ID", "🇮🇩", "Indonesia", "62"),
        CountryOption("JP", "🇯🇵", "Japan", "81"),
        CountryOption("MY", "🇲🇾", "Malaysia", "60"),
        CountryOption("NP", "🇳🇵", "Nepal", "977"),
        CountryOption("NL", "🇳🇱", "Netherlands", "31"),
        CountryOption("NZ", "🇳🇿", "New Zealand", "64"),
        CountryOption("OM", "🇴🇲", "Oman", "968"),
        CountryOption("PK", "🇵🇰", "Pakistan", "92"),
        CountryOption("PH", "🇵🇭", "Philippines", "63"),
        CountryOption("QA", "🇶🇦", "Qatar", "974"),
        CountryOption("SA", "🇸🇦", "Saudi Arabia", "966"),
        CountryOption("SG", "🇸🇬", "Singapore", "65"),
        CountryOption("LK", "🇱🇰", "Sri Lanka", "94"),
        CountryOption("TH", "🇹🇭", "Thailand", "66"),
        CountryOption("TR", "🇹🇷", "Turkey", "90"),
        CountryOption("US", "🇺🇸", "United States", "1"),
        CountryOption("VN", "🇻🇳", "Vietnam", "84")
    )

    fun byCallingCode(callingCode: String): CountryOption {
        return countries.firstOrNull { it.callingCode == callingCode } ?: countries.first()
    }

    fun resolve(iso: String?, callingCode: String): CountryOption {
        val cleanIso = iso?.trim().orEmpty()
        if (cleanIso.isNotEmpty()) {
            countries.firstOrNull { it.iso.equals(cleanIso, ignoreCase = true) && it.callingCode == callingCode }
                ?.let { return it }
            countries.firstOrNull { it.iso.equals(cleanIso, ignoreCase = true) }
                ?.let { return it }
        }
        return byCallingCode(callingCode)
    }

    fun indexOf(iso: String?, callingCode: String): Int {
        val resolved = resolve(iso, callingCode)
        val index = countries.indexOfFirst { it.iso == resolved.iso }
        return if (index >= 0) index else 0
    }

    fun indexOfCallingCode(callingCode: String): Int {
        val index = countries.indexOfFirst { it.callingCode == callingCode }
        return if (index >= 0) index else 0
    }

    fun isSupportedCallingCode(callingCode: String): Boolean {
        return callingCode.matches(Regex("^[1-9]\\d{0,3}$"))
    }
}
