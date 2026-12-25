package pw.komet.app.frontend.chats.chat.viewer

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.frontend.chats.info.SharedContentItem
import pw.komet.app.frontend.chats.info.SharedContentPage

data class MediaFeedSnapshot(
    val items: List<SharedContentItem>,
    val total: Int,
    val reachedEnd: Boolean,
)

/**
 * The photos and videos of one chat, newest first, as the viewer pages through them: a port
 * of the original's `_ChatMediaIndex`. The first page is asked around the newest message and
 * every later one backwards from the oldest item known, until the opened media turns up.
 *
 * Deviations: the index lives as long as the viewer, not the process — a process-wide one
 * never learns of media sent after it was built and then walks the whole chat looking for
 * it; and the walk stops as soon as it has passed the opened message's time, since the
 * feed is ordered by time and the media cannot lie further back (a forward the server does
 * not index would otherwise cost forty requests).
 */
class MediaFeed(
    private val resolveAnchor: suspend () -> String?,
    private val fetchPage: suspend (anchor: String, initial: Boolean) -> SharedContentPage,
) {
    private val mutex = Mutex()
    private val items = ArrayList<SharedContentItem>()
    private val seen = HashSet<String>()
    private var total = 0
    private var reachedEnd = false
    private var started = false
    private var cursor: String? = null

    suspend fun find(key: String, time: Long): MediaFeedSnapshot? = mutex.withLock {
        repeat(MAX_PAGES) {
            if (key in seen) return snapshot()
            if (reachedEnd || passed(time)) return null
            nextPage()
        }
        if (key in seen) snapshot() else null
    }

    suspend fun loadMore(): MediaFeedSnapshot = mutex.withLock {
        if (!reachedEnd) nextPage()
        snapshot()
    }

    private fun passed(time: Long): Boolean {
        val oldest = items.lastOrNull() ?: return false
        return time > 0L && oldest.time < time
    }

    private suspend fun nextPage() {
        val initial = !started
        val anchor = if (initial) resolveAnchor() else cursor ?: items.lastOrNull()?.messageId
        if (anchor.isNullOrEmpty()) {
            reachedEnd = true
            return
        }
        val page = fetchPage(anchor, initial)
        started = true
        cursor = page.next
        if (page.total > total) total = page.total
        val fresh = page.items.filter { seen.add(it.key) }
        if (fresh.isEmpty()) {
            if (page.next == null) reachedEnd = true
            return
        }
        val oldest = items.lastOrNull()
        items.addAll(fresh)
        if (oldest != null && fresh.first().time > oldest.time) items.sortByDescending { it.time }
        if (page.end) reachedEnd = true
    }

    private fun snapshot(): MediaFeedSnapshot {
        val counted = items.size
        return MediaFeedSnapshot(
            items = items.toList(),
            total = if (reachedEnd) counted else maxOf(total, counted),
            reachedEnd = reachedEnd,
        )
    }

    private companion object {
        const val MAX_PAGES = 40
    }
}
