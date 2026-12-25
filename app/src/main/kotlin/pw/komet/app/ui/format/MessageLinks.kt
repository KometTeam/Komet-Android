package pw.komet.app.ui.format

/** Where a link sits in the message text, and where it points. */
data class LinkSpan(val start: Int, val end: Int, val url: String)

/**
 * Links are found in the text itself: the server sends no ranges for bare URLs, and the
 * original detects them client-side the same way.
 */
object MessageLinks {
    private val pattern = Regex(
        """((?:https?|komet|max)://[^\s<>]+""" +
            """|www\.[^\s<>]+""" +
            """|(?<![\w.@/-])max\.ru(?![\w.-])(?:/[^\s<>]*)?)""",
        RegexOption.IGNORE_CASE,
    )

    /** Trailing punctuation is sentence, not address. */
    private const val TRAILING = ".,;:!?)]}\"'»"

    fun spans(text: String): List<LinkSpan> {
        if (text.isEmpty()) return emptyList()
        return pattern.findAll(text).mapNotNull { match ->
            var end = match.range.last + 1
            while (end > match.range.first && text[end - 1] in TRAILING) end--
            val raw = text.substring(match.range.first, end)
            if (raw.isEmpty()) null else LinkSpan(match.range.first, end, target(raw))
        }.toList()
    }

    fun target(raw: String): String = if (raw.contains("://")) raw else "https://$raw"

    private val domain = Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)*\\.[a-z]{2,}$", RegexOption.IGNORE_CASE)

    /**
     * The site [shown] names when it reads as an address of another site than [url] leads to —
     * "bank.ru" over a link to somewhere else — or null. Words that are no address claim nothing.
     */
    fun claimedOtherHost(shown: String, url: String): String? {
        val words = shown.trim().trimEnd(*TRAILING.toCharArray())
        if (words.isEmpty() || words.any(Char::isWhitespace)) return null
        val claimed = hostOf(words)?.lowercase()?.takeIf(domain::matches) ?: return null
        val actual = hostOf(url)?.lowercase()
        return claimed.takeIf { it != actual }
    }

    fun hostOf(url: String): String? = runCatching {
        java.net.URI(target(url)).host?.removePrefix("www.")
    }.getOrNull()?.takeIf { it.isNotEmpty() }
}
