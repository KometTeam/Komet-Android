package pw.komet.app.frontend.chats.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.data.chats.MessageSearchHit
import pw.komet.app.data.chats.MessageSearchPage

/** A stored message as the encrypted search reads it: its plaintext, or null when it has none. */
class SearchCandidate(val messageId: String, val senderId: Long, val time: Long, val text: String?)

/**
 * In-chat search for an encrypted chat (deviation: the original, like MSG_SEARCH, matches the
 * ciphertext and so finds nothing). The stored history is walked newest first through [older] —
 * a page before a time, already decrypted — and every message whose text holds all the words
 * typed, in any case, is a hit, the words being what is highlighted. The walk is done once per
 * query and handed out [PAGE] at a time, the marker being how many were handed out, as
 * MSG_SEARCH's is. Only what is stored can be found: history never loaded is not searched.
 */
class EncryptedSearch(private val older: suspend (before: Long, limit: Int) -> List<SearchCandidate>) {
    private var query: String? = null
    private var found: List<MessageSearchHit> = emptyList()

    suspend fun search(text: String, marker: String?): MessageSearchPage {
        val words = words(text)
        if (words.isEmpty()) return MessageSearchPage.EMPTY
        if (marker == null || query != text) {
            found = withContext(Dispatchers.Default) { walk(words) }
            query = text
        }
        val from = marker?.toIntOrNull() ?: 0
        val hits = found.drop(from).take(PAGE)
        val next = (from + hits.size).takeIf { hits.isNotEmpty() && it < found.size }?.toString()
        return MessageSearchPage(hits, found.size, next)
    }

    private suspend fun walk(words: List<String>): List<MessageSearchHit> {
        val hits = ArrayList<MessageSearchHit>()
        var before = Long.MAX_VALUE
        while (true) {
            val page = older(before, SCAN)
            if (page.isEmpty()) break
            for (candidate in page) {
                val body = candidate.text ?: continue
                if (matches(body, words)) {
                    hits.add(MessageSearchHit(candidate.messageId, candidate.senderId, candidate.time, body, words))
                }
            }
            val oldest = page.minOf { it.time }
            if (page.size < SCAN || oldest >= before) break
            before = oldest
        }
        return hits
    }

    companion object {
        const val PAGE = 50
        private const val SCAN = 400

        fun words(text: String): List<String> = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

        fun matches(text: String, words: List<String>): Boolean =
            words.isNotEmpty() && words.all { text.contains(it, ignoreCase = true) }
    }
}
