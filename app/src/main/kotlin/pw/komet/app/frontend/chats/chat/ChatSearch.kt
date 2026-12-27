package pw.komet.app.frontend.chats.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.data.chats.MessageSearchHit
import pw.komet.app.data.chats.MessageSearchPage

/**
 * The in-chat search. A keystroke cancels the request the previous one started, so a slow
 * answer can never overwrite the results of a newer query.
 *
 * Telegram's way of going through what was found (deviation: the original only lists the
 * hits): the newest hit is shown in the chat at once, the arrows step to older and newer ones,
 * and the counter says which of [total] it is; pages beyond the first are asked for as the
 * steps reach them. The list of hits is a toggle, and a hit picked from it is shown the same
 * way. The screen follows [moves], so a step back onto the same hit still scrolls to it.
 */
class ChatSearch(
    private val scope: CoroutineScope,
    private val onOpen: suspend () -> Unit = {},
    private val search: suspend (query: String, marker: String?) -> MessageSearchPage,
) {
    var active by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var results by mutableStateOf<List<MessageSearchHit>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set

    /** Tells "nothing found" apart from "nothing asked for yet". */
    var performed by mutableStateOf(false)
        private set

    var total by mutableIntStateOf(0)
        private set

    /** Which of [results] is shown in the chat, newest first; -1 when none is. */
    var index by mutableIntStateOf(-1)
        private set

    var showingList by mutableStateOf(false)
        private set

    var moves by mutableIntStateOf(0)
        private set

    val current: MessageSearchHit? get() = results.getOrNull(index)

    val canOlder: Boolean get() = index + 1 < results.size || hasMore
    val canNewer: Boolean get() = index > 0

    private val hasMore: Boolean get() = nextMarker != null && results.size < total

    private var nextMarker: String? = null
    private var running: Job? = null
    private var paging: Job? = null

    fun open() {
        if (active) return
        active = true
        scope.launch { onOpen() }
    }

    fun close() {
        running?.cancel()
        paging?.cancel()
        active = false
        query = ""
        clearResults()
        loading = false
        performed = false
        showingList = false
    }

    fun onQueryChanged(text: String) {
        query = text
        running?.cancel()
        paging?.cancel()
        if (text.isBlank()) {
            clearResults()
            loading = false
            performed = false
            return
        }
        running = scope.launch {
            delay(DEBOUNCE_MILLIS)
            run(text)
        }
    }

    fun submit() {
        val text = query
        if (text.isBlank()) return
        running?.cancel()
        paging?.cancel()
        running = scope.launch { run(text) }
    }

    /** One hit back in time, fetching the next page first when the step leaves this one. */
    fun older() {
        if (index + 1 < results.size) {
            step(index + 1)
            if (results.size - index <= PREFETCH) loadMore()
            return
        }
        if (!hasMore || paging?.isActive == true) return
        val target = index + 1
        paging = scope.launch {
            fetchMore()
            if (target < results.size) step(target)
        }
    }

    fun newer() {
        if (index > 0) step(index - 1)
    }

    fun toggleList() {
        showingList = !showingList
    }

    /** The chat is being moved elsewhere — to a date — so the list gives way to it. */
    fun hideList() {
        showingList = false
    }

    fun show(hit: MessageSearchHit) {
        val at = results.indexOfFirst { it.messageId == hit.messageId }
        showingList = false
        if (at >= 0) step(at)
    }

    private fun step(to: Int) {
        index = to
        moves++
    }

    private fun loadMore() {
        if (!hasMore || paging?.isActive == true) return
        paging = scope.launch { fetchMore() }
    }

    private suspend fun fetchMore() {
        val text = query
        val page = try {
            search(text, nextMarker)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return
        }
        if (text != query) return
        val known = results.mapTo(HashSet()) { it.messageId }
        results = results + page.hits.filterNot { it.messageId in known }
        total = maxOf(page.total, results.size)
        nextMarker = page.nextMarker
    }

    private suspend fun run(text: String) {
        loading = true
        val page = try {
            search(text, null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            MessageSearchPage.EMPTY
        }
        results = page.hits.distinctBy { it.messageId }
        total = page.total
        nextMarker = page.nextMarker
        loading = false
        performed = true
        if (page.hits.isEmpty()) index = -1 else step(0)
    }

    private fun clearResults() {
        results = emptyList()
        total = 0
        nextMarker = null
        index = -1
    }

    private companion object {
        const val DEBOUNCE_MILLIS = 300L
        const val PREFETCH = 5
    }
}
