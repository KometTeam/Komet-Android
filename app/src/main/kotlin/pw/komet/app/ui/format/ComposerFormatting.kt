package pw.komet.app.ui.format

/** What the composer can put on a selection; the rest of the formats are read-only. */
val ComposerFormats = listOf(
    TextFormat.Strong,
    TextFormat.Emphasized,
    TextFormat.Underline,
    TextFormat.Strikethrough,
    TextFormat.Quote,
)

/**
 * The formatting the composer holds while a message is being written: a set of intervals per
 * format, kept aligned with the text as it is edited. Pure, so the editing rules are testable
 * without a text field.
 */
class ComposerFormatting {
    private data class Span(var start: Int, var end: Int)

    private data class Mention(var start: Int, var end: Int, val userId: Long)

    private data class Animoji(var start: Int, var end: Int, val id: Long, val lottieUrl: String)

    private val spans = mutableMapOf<TextFormat, MutableList<Span>>()
    private val mentions = mutableListOf<Mention>()
    private val animoji = mutableListOf<Animoji>()

    val isEmpty: Boolean get() = spans.isEmpty() && mentions.isEmpty() && animoji.isEmpty()

    fun clear() {
        spans.clear()
        mentions.clear()
        animoji.clear()
    }

    /** True when every character of the selection already carries [format]. */
    fun isActive(format: TextFormat, start: Int, end: Int): Boolean {
        if (end <= start) return false
        return covers(spans[format], start, end)
    }

    /** Applies [format] to the whole selection, or removes it when it is already covered. */
    fun toggle(format: TextFormat, start: Int, end: Int) {
        if (end <= start || format !in ComposerFormats) return
        val list = spans.getOrPut(format) { mutableListOf() }
        if (covers(list, start, end)) subtract(list, start, end) else add(list, start, end)
        if (list.isEmpty()) spans.remove(format)
    }

    /** A mention picked from the panel: it names a person, so it carries their id. */
    fun addMention(start: Int, end: Int, userId: Long) {
        if (end <= start) return
        mentions.removeAll { start < it.end && end > it.start }
        mentions += Mention(start, end, userId)
        mentions.sortBy { it.start }
    }

    /**
     * An animoji from the panel: the emoji itself stands in the text and the range names the
     * server's animation, as the original's `buildContent` sends it.
     */
    fun addAnimoji(start: Int, end: Int, id: Long, lottieUrl: String) {
        if (end <= start) return
        animoji.removeAll { start < it.end && end > it.start }
        animoji += Animoji(start, end, id, lottieUrl)
        animoji.sortBy { it.start }
    }

    /** Seeds the composer from a message being edited; unsupported formats are dropped. */
    fun load(ranges: List<FormatRange>) {
        clear()
        for (range in ranges) {
            if (range.format == TextFormat.UserMention) {
                range.entityId?.let { mentions += Mention(range.start, range.end, it) }
                continue
            }
            if (range.format == TextFormat.Animoji) {
                val id = range.entityId
                val url = range.url
                if (id != null && url != null) animoji += Animoji(range.start, range.end, id, url)
                continue
            }
            if (range.format !in ComposerFormats) continue
            spans.getOrPut(range.format) { mutableListOf() } += Span(range.start, range.end)
        }
        mentions.sortBy { it.start }
        animoji.sortBy { it.start }
        spans.values.forEach(::normalize)
    }

    fun ranges(): List<FormatRange> {
        val result = mutableListOf<FormatRange>()
        spans.forEach { (format, list) ->
            list.mapTo(result) { FormatRange(format, it.start, it.end - it.start) }
        }
        mentions.mapTo(result) {
            FormatRange(
                format = TextFormat.UserMention,
                start = it.start,
                length = it.end - it.start,
                entityId = it.userId,
            )
        }
        animoji.mapTo(result) {
            FormatRange(
                format = TextFormat.Animoji,
                start = it.start,
                length = it.end - it.start,
                entityId = it.id,
                url = it.lottieUrl,
            )
        }
        return result
    }

    /**
     * Keeps the intervals on the text they describe after an edit. The changed region is found
     * as the gap between the common prefix and suffix: what is anchored inside it is dropped,
     * because there is no longer any text to carry it.
     */
    fun remap(oldText: String, newText: String) {
        if (isEmpty || oldText == newText) return
        val oldLength = oldText.length
        val newLength = newText.length
        val maxPrefix = minOf(oldLength, newLength)

        var prefix = 0
        while (prefix < maxPrefix && oldText[prefix] == newText[prefix]) prefix++
        var suffix = 0
        while (
            suffix < maxPrefix - prefix &&
            oldText[oldLength - 1 - suffix] == newText[newLength - 1 - suffix]
        ) {
            suffix++
        }

        val changeStart = prefix
        val changeEnd = oldLength - suffix
        val delta = newLength - oldLength

        fun mapStart(offset: Int) = when {
            offset < changeStart -> offset
            offset >= changeEnd -> offset + delta
            else -> changeStart
        }

        fun mapEnd(offset: Int) = when {
            offset <= changeStart -> offset
            offset >= changeEnd -> offset + delta
            else -> changeStart
        }

        mentions.removeAll { changeStart < it.end && changeEnd > it.start }
        mentions.forEach {
            it.start = mapStart(it.start)
            it.end = mapEnd(it.end)
        }
        animoji.removeAll { changeStart < it.end && changeEnd > it.start }
        animoji.forEach {
            it.start = mapStart(it.start)
            it.end = mapEnd(it.end)
        }

        val emptied = mutableListOf<TextFormat>()
        spans.forEach { (format, list) ->
            list.forEach {
                it.start = mapStart(it.start)
                it.end = mapEnd(it.end)
            }
            list.removeAll { it.end <= it.start }
            normalize(list)
            if (list.isEmpty()) emptied += format
        }
        emptied.forEach(spans::remove)
    }

    private companion object {
        fun covers(list: List<Span>?, start: Int, end: Int): Boolean {
            if (list.isNullOrEmpty()) return false
            var cursor = start
            for (span in list.sortedBy { it.start }) {
                if (span.start > cursor) return false
                if (span.end > cursor) cursor = span.end
                if (cursor >= end) return true
            }
            return cursor >= end
        }

        fun add(list: MutableList<Span>, start: Int, end: Int) {
            list += Span(start, end)
            normalize(list)
        }

        fun subtract(list: MutableList<Span>, start: Int, end: Int) {
            val kept = mutableListOf<Span>()
            for (span in list) {
                if (span.end <= start || span.start >= end) {
                    kept += span
                    continue
                }
                if (span.start < start) kept += Span(span.start, start)
                if (span.end > end) kept += Span(end, span.end)
            }
            list.clear()
            list += kept
            normalize(list)
        }

        /** Touching or overlapping intervals of one format are one interval. */
        fun normalize(list: MutableList<Span>) {
            if (list.size < 2) return
            list.sortBy { it.start }
            val merged = mutableListOf(list.first())
            for (span in list.drop(1)) {
                val last = merged.last()
                if (span.start <= last.end) {
                    if (span.end > last.end) last.end = span.end
                } else {
                    merged += span
                }
            }
            list.clear()
            list += merged
        }
    }
}
