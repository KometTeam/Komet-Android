package pw.komet.app.data.chats

import pw.komet.app.backend.protocol.ChatMessageSearchResponse

/** One MSG_SEARCH hit: the matched message plus the terms the server matched it on. */
data class MessageSearchHit(
    val messageId: String,
    val senderId: Long,
    val time: Long,
    val text: String,
    val highlights: List<String>,
)

/** One page of MSG_SEARCH: its hits, how many there are in all, and where the next page starts. */
/** [nextMarker] is opaque: the server's count handed out so far, or the SDK's cursor. */
data class MessageSearchPage(val hits: List<MessageSearchHit>, val total: Int, val nextMarker: String?) {
    companion object {
        val EMPTY = MessageSearchPage(emptyList(), 0, null)
    }
}

object MessageSearchParser {
    /** A page with no `total` counts what it holds; a page with no hits leads nowhere further. */
    fun page(response: ChatMessageSearchResponse): MessageSearchPage {
        val found = hits(response)
        return MessageSearchPage(
            hits = found,
            total = maxOf(response.total ?: 0, found.size),
            nextMarker = response.marker?.takeIf { found.isNotEmpty() }?.toString(),
        )
    }

    fun hits(response: ChatMessageSearchResponse): List<MessageSearchHit> =
        response.result.mapNotNull { hit ->
            val message = hit.message ?: return@mapNotNull null
            val id = message.resolvedId ?: return@mapNotNull null
            MessageSearchHit(
                messageId = id,
                senderId = message.resolvedSender,
                time = message.resolvedTime,
                text = message.text.orEmpty(),
                highlights = hit.highlights.filter { it.isNotBlank() },
            )
        }

    /**
     * Where to emphasise [text], merged and in order. Matching runs over the original
     * string rather than a lowercased copy, because case folding can change a string's
     * length and shift every index after it.
     */
    fun highlightRanges(text: String, highlights: List<String>): List<IntRange> {
        if (text.isEmpty()) return emptyList()
        val found = ArrayList<IntRange>()
        for (term in highlights) {
            if (term.isEmpty()) continue
            var start = 0
            while (start <= text.length - term.length) {
                val at = text.indexOf(term, start, ignoreCase = true)
                if (at < 0) break
                found.add(at until at + term.length)
                start = at + term.length
            }
        }
        if (found.isEmpty()) return emptyList()
        found.sortBy { it.first }
        val merged = ArrayList<IntRange>(found.size)
        for (range in found) {
            val last = merged.lastOrNull()
            if (last != null && range.first <= last.last + 1) {
                if (range.last > last.last) merged[merged.size - 1] = last.first..range.last
            } else {
                merged.add(range)
            }
        }
        return merged
    }
}
