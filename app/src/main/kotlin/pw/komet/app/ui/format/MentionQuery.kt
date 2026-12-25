package pw.komet.app.ui.format

/** The `@word` being typed: where it starts, where the cursor is, and what was typed after `@`. */
data class MentionQuery(val start: Int, val end: Int, val text: String)

/**
 * Finds the mention the cursor sits in. Pure, so the rules that decide when the panel opens
 * are testable on their own.
 */
object Mentions {
    private const val MAX_QUERY_LENGTH = 32

    /** A mention starts a word, so only whitespace may stand in front of the `@`. */
    fun queryAt(text: String, cursor: Int): MentionQuery? {
        if (cursor <= 0 || cursor > text.length) return null
        var index = cursor - 1
        while (index >= 0) {
            val char = text[index]
            if (char == '@') break
            if (char.isBreak()) return null
            if (cursor - index > MAX_QUERY_LENGTH) return null
            index--
        }
        if (index < 0) return null
        if (index > 0 && !text[index - 1].isBreak()) return null
        return MentionQuery(index, cursor, text.substring(index + 1, cursor))
    }

    /** A prefix of the name or of any of its words, and a plain substring as the last resort. */
    fun matches(name: String, query: String): Boolean {
        if (query.isEmpty()) return true
        val lower = name.lowercase()
        if (lower.startsWith(query)) return true
        if (lower.split(' ').any { it.startsWith(query) }) return true
        return lower.contains(query)
    }

    private fun Char.isBreak(): Boolean = this == ' ' || this == '\n' || this == '\t'
}
