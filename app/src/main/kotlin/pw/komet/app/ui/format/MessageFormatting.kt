package pw.komet.app.ui.format

/** A range type the server sends in `elements`; anything else stays plain text. */
enum class TextFormat(val wireName: String) {
    Heading("HEADING"),
    Strong("STRONG"),
    Emphasized("EMPHASIZED"),
    Underline("UNDERLINE"),
    Strikethrough("STRIKETHROUGH"),
    Monospaced("MONOSPACED"),
    Quote("QUOTE"),
    Link("LINK"),
    Animoji("ANIMOJI"),
    UserMention("USER_MENTION"),
    ;

    companion object {
        private val byWireName = entries.associateBy(TextFormat::wireName)

        fun fromWireName(raw: String?): TextFormat? =
            raw?.uppercase()?.let(byWireName::get)
    }
}

/** One `elements` entry: which part of the text it covers and what it points at. */
data class FormatRange(
    val format: TextFormat,
    val start: Int,
    val length: Int,
    val entityId: Long? = null,
    val entityName: String? = null,
    val url: String? = null,
) {
    val end: Int get() = start + length
}

/** What a tap on a piece of text opens. */
sealed interface TextTarget {
    /** [claimedHost]: the words of the link name a site other than the one it leads to. */
    data class Url(val url: String, val claimedHost: String? = null) : TextTarget

    data class Mention(val userId: Long) : TextTarget

    /** A `@name` the server did not resolve to an id; it has to be looked up. */
    data class Nickname(val name: String) : TextTarget
}

/** A run of text that shares one set of formats and at most one tap target. */
data class TextPiece(
    val text: String,
    val formats: Set<TextFormat> = emptySet(),
    val target: TextTarget? = null,
    /** An ANIMOJI run: the server's animation drawn in place of the emoji it covers. */
    val animojiUrl: String? = null,
)

/**
 * QUOTE is the only format the original renders as its own paragraph, so the text is split
 * into blocks and everything else stays inline.
 */
data class TextBlock(val quote: Boolean, val pieces: List<TextPiece>)

/**
 * Turns the server's ranges into what the bubble draws. Pure: the Compose layer only maps
 * formats to styles and pieces to spans.
 */
object MessageFormatting {
    const val JUMBO_ANIMOJI_LIMIT = 4

    /** `@name` written in the text; the server sends no range for those. */
    private val mentionPattern = Regex("""(?<![\w@/])@([A-Za-z0-9_]{2,32})""")

    /**
     * The runs the text falls into, as the original's `segmentizeFormats` produces them.
     * [detectEntities] is off for the composer: it styles only what it put there itself,
     * so a half-typed address does not flicker into a link under the cursor.
     */
    fun pieces(
        text: String,
        ranges: List<FormatRange>,
        detectEntities: Boolean = true,
    ): List<TextPiece> {
        if (text.isEmpty()) return emptyList()
        val mentions = if (detectEntities) nicknames(text, ranges) else emptyList()
        val resolved = if (detectEntities) withAutoLinks(text, ranges) else ranges
        return segments(text, resolved).flatMap { segment ->
            val target = segment.target(text)
            if (target != null) {
                listOf(TextPiece(text.substring(segment.start, segment.end), segment.formats, target, segment.animojiUrl))
            } else {
                splitByMentions(segment.start, segment.end, mentions).map { part ->
                    TextPiece(
                        text.substring(part.start, part.end),
                        segment.formats,
                        part.nickname?.let(TextTarget::Nickname),
                        segment.animojiUrl,
                    )
                }
            }
        }
    }

    /**
     * The animations of a message made of animoji alone — at most [limit] of them, with nothing
     * but spaces around — which the original draws large and without a bubble
     * (`animojiOnlyLottieUrls`); null for anything else.
     */
    fun animojiOnly(text: String, ranges: List<FormatRange>, limit: Int = JUMBO_ANIMOJI_LIMIT): List<String>? {
        if (text.isEmpty()) return null
        val animoji = ranges.filter { it.format == TextFormat.Animoji && it.url != null }.sortedBy { it.start }
        if (animoji.isEmpty() || animoji.size > limit) return null
        var cursor = 0
        for (range in animoji) {
            val start = range.start.coerceIn(0, text.length)
            if (start < cursor) return null
            if (text.substring(cursor, start).isNotBlank()) return null
            cursor = range.end.coerceIn(0, text.length)
        }
        if (text.substring(cursor).isNotBlank()) return null
        return animoji.mapNotNull { it.url }
    }

    /** The same runs grouped into paragraphs: QUOTE is drawn as a block of its own. */
    fun blocks(text: String, ranges: List<FormatRange>): List<TextBlock> {
        val blocks = mutableListOf<TextBlock>()
        var pending = mutableListOf<TextPiece>()
        var quote = false

        fun close() {
            val trimmed = trimEdges(pending)
            if (trimmed.isNotEmpty()) blocks += TextBlock(quote, trimmed)
            pending = mutableListOf()
        }

        for (piece in pieces(text, ranges)) {
            if (piece.formats.contains(TextFormat.Quote) != quote) {
                close()
                quote = !quote
            }
            pending += piece
        }
        close()
        return blocks
    }

    /** The original only auto-detects addresses when the server named none itself. */
    private fun withAutoLinks(text: String, ranges: List<FormatRange>): List<FormatRange> {
        if (ranges.any { it.format == TextFormat.Link }) return ranges
        val found = MessageLinks.spans(text)
        if (found.isEmpty()) return ranges
        return ranges + found.map {
            FormatRange(
                format = TextFormat.Link,
                start = it.start,
                length = it.end - it.start,
                url = it.url,
            )
        }
    }

    private fun nicknames(text: String, ranges: List<FormatRange>): List<Mention> {
        if (!text.contains('@')) return emptyList()
        val claimed = ranges.filter {
            it.format == TextFormat.Link || it.format == TextFormat.UserMention
        }
        return mentionPattern.findAll(text).mapNotNull { match ->
            val start = match.range.first
            val end = match.range.last + 1
            if (claimed.any { start < it.end && end > it.start }) {
                null
            } else {
                Mention(start, end, match.groupValues[1])
            }
        }.toList()
    }

    private fun splitByMentions(start: Int, end: Int, mentions: List<Mention>): List<Part> {
        val inside = mentions.filter { it.end > start && it.start < end }
        if (inside.isEmpty()) return listOf(Part(start, end, null))
        val points = sortedSetOf(start, end)
        inside.forEach {
            if (it.start > start) points += it.start
            if (it.end < end) points += it.end
        }
        val bounds = points.toList()
        return (0 until bounds.size - 1).map { index ->
            val from = bounds[index]
            val to = bounds[index + 1]
            Part(from, to, inside.firstOrNull { it.start <= from && it.end >= to }?.name)
        }
    }

    private fun segments(text: String, ranges: List<FormatRange>): List<Segment> {
        val length = text.length
        val clamped = ranges.mapNotNull { range ->
            val start = range.start.coerceIn(0, length)
            val end = range.end.coerceIn(0, length)
            if (end <= start) null else range.copy(start = start, length = end - start)
        }
        if (clamped.isEmpty()) return listOf(Segment(0, length, emptySet(), null, null, null, null))

        val points = sortedSetOf(0, length)
        clamped.forEach {
            points += it.start
            points += it.end
        }
        val bounds = points.toList()
        return (0 until bounds.size - 1).mapNotNull { index ->
            val start = bounds[index]
            val end = bounds[index + 1]
            if (end <= start) return@mapNotNull null
            val covering = clamped.filter { it.start <= start && it.end >= end }
            Segment(
                start = start,
                end = end,
                formats = covering.mapTo(mutableSetOf()) { it.format },
                url = covering.firstOrNull { it.format == TextFormat.Link }?.url,
                mentionId = covering.firstOrNull { it.format == TextFormat.UserMention }?.entityId,
                mentionName = covering
                    .firstOrNull { it.format == TextFormat.UserMention }?.entityName,
                animojiUrl = covering.firstOrNull { it.format == TextFormat.Animoji }?.url,
            )
        }
    }

    /** A block break already separates the paragraphs; the newlines around it would double it. */
    private fun trimEdges(pieces: MutableList<TextPiece>): List<TextPiece> {
        while (pieces.isNotEmpty()) {
            val head = pieces.first()
            val trimmed = head.text.trimStart('\n')
            if (trimmed.isEmpty()) {
                pieces.removeAt(0)
            } else {
                pieces[0] = head.copy(text = trimmed)
                break
            }
        }
        while (pieces.isNotEmpty()) {
            val tail = pieces.last()
            val trimmed = tail.text.trimEnd('\n')
            if (trimmed.isEmpty()) {
                pieces.removeAt(pieces.size - 1)
            } else {
                pieces[pieces.size - 1] = tail.copy(text = trimmed)
                break
            }
        }
        return pieces
    }

    private data class Mention(val start: Int, val end: Int, val name: String)

    private data class Part(val start: Int, val end: Int, val nickname: String?)

    private data class Segment(
        val start: Int,
        val end: Int,
        val formats: Set<TextFormat>,
        val url: String?,
        val mentionId: Long?,
        val mentionName: String?,
        val animojiUrl: String?,
    ) {
        fun target(text: String): TextTarget? = when {
            mentionId != null && mentionId != 0L -> TextTarget.Mention(mentionId)
            mentionName != null -> TextTarget.Nickname(mentionName)
            url != null -> TextTarget.Url(url, MessageLinks.claimedOtherHost(text.substring(start, end), url))
            else -> null
        }
    }
}
