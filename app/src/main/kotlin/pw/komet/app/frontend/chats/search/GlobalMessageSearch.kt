package pw.komet.app.frontend.chats.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import pw.komet.app.frontend.chats.chat.MessageTarget

data class MessageSearchHit(
    val chatId: Long,
    val messageId: String,
    val text: String?,
    val time: Long,
    val highlights: List<String>,
) {
    val target: MessageTarget get() = MessageTarget(messageId, time)
}

data class GlobalMessagePage(val hits: List<MessageSearchHit>, val nextCursor: String?) {
    internal fun visible(encryptedChats: Set<Long>, encryptedText: (String) -> Boolean): GlobalMessagePage =
        copy(hits = hits.filterNot { it.chatId in encryptedChats || (it.text != null && encryptedText(it.text)) })
}

internal data class MessageResults(
    val hits: List<MessageSearchHit> = emptyList(),
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val pages: Int = 0,
) {
    val autoLoad: Boolean get() = pages > 0 && hasMore && !failed && !loading
}

internal class GlobalMessageSearch(
    private val query: String,
    private val fetch: suspend (query: String, cursor: String?) -> GlobalMessagePage,
) {
    private val seen = HashSet<Pair<Long, String>>()
    private val cursors = HashSet<String>()
    private var cursor: String? = null

    var results by mutableStateOf(MessageResults(hasMore = query.isNotBlank()))
        private set

    suspend fun load() {
        if (results.loading || !results.hasMore) return
        results = results.copy(loading = true, failed = false)
        try {
            val page = fetch(query, cursor)
            currentCoroutineContext().ensureActive()
            val added = page.hits.filter { seen.add(it.chatId to it.messageId) }
            cursor = page.nextCursor?.takeIf(cursors::add)
            results = MessageResults(
                hits = results.hits + added,
                hasMore = cursor != null,
                pages = results.pages + 1,
            )
        } catch (cancelled: CancellationException) {
            results = results.copy(loading = false)
            throw cancelled
        } catch (_: Exception) {
            results = results.copy(loading = false, failed = true)
        }
    }
}
