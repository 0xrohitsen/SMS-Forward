package sms.forward.ask.domain

sealed interface TelegramSplitResult {
    data class Parts(val chunks: List<String>) : TelegramSplitResult
    data object ExceedsBound : TelegramSplitResult
}

object MessageFormatter {
    const val TELEGRAM_SAFE_PART_CHARS = 4000
    const val TELEGRAM_MAX_PARTS = 4

    fun formatForwardText(sender: String, body: String): String {
        val cleanSender = sender.trim().ifEmpty { "Unknown" }
        return "Fwd from $cleanSender:\n$body"
    }

    fun splitForTelegram(
        text: String,
        maxChars: Int = TELEGRAM_SAFE_PART_CHARS,
        maxParts: Int = TELEGRAM_MAX_PARTS
    ): TelegramSplitResult {
        if (text.isEmpty()) return TelegramSplitResult.Parts(listOf(""))
        if (text.length <= maxChars) return TelegramSplitResult.Parts(listOf(text))

        val chunks = mutableListOf<String>()
        var index = 0
        while (index < text.length) {
            if (chunks.size >= maxParts) {
                return TelegramSplitResult.ExceedsBound
            }
            val hardEnd = minOf(index + maxChars, text.length)
            var splitAt = hardEnd
            if (hardEnd < text.length) {
                val newline = text.lastIndexOf('\n', hardEnd - 1)
                val space = text.lastIndexOf(' ', hardEnd - 1)
                val candidate = maxOf(newline, space)
                if (candidate > index + maxChars / 2) {
                    splitAt = candidate + 1
                }
            }
            chunks.add(text.substring(index, splitAt))
            index = splitAt
        }
        return TelegramSplitResult.Parts(chunks)
    }
}
