package pw.komet.app.frontend.chats.chat.viewer

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CancellationException
import pw.komet.app.frontend.chats.chat.MediaAttach

/**
 * What a tap on a media hands the viewer: the message it belongs to, all of its media and the
 * one tapped. [origin] is the tile's rect the viewer opens out of; [sourceName] is the name the
 * sent line shows — the original passes the chat's own.
 */
class MediaViewerRequest(
    val chatId: Long?,
    val messageId: String,
    val senderId: Long,
    val time: Long,
    val caption: String?,
    val media: List<MediaAttach>,
    val initialIndex: Int,
    val origin: Rect?,
    val sourceName: String?,
    val useChatFeed: Boolean = true,
)

/**
 * What the viewer needs from outside: the chat's feed, video addresses and readable captions.
 * [newFeed] is asked once per opened viewer.
 */
interface MediaViewerSource {
    fun newFeed(chatId: Long): MediaFeed

    suspend fun videoSources(chatId: Long, messageId: String, media: MediaAttach): Map<String, String>

    suspend fun caption(chatId: Long, raw: String?): String?

    fun senderName(senderId: Long): String?
}

/**
 * The pages, the current one and how far the feed has been read — a port of the original's
 * `_PhotoViewerScreenState`. Pages are newest first and the pager is reversed, so older media
 * is to the left. [pagerGeneration] changes when the feed replaces the pages under the
 * current one, which is when the pager has to be rebuilt on the new index.
 */
@Stable
class MediaViewerState(
    private val request: MediaViewerRequest,
    private val source: MediaViewerSource,
) {
    var items by mutableStateOf(
        localViewerItems(request.messageId, request.senderId, request.time, request.caption, request.media),
    )
        private set
    var index by mutableIntStateOf((items.size - 1 - request.initialIndex).coerceIn(0, (items.size - 1).coerceAtLeast(0)))
        private set
    var pagerGeneration by mutableIntStateOf(0)
        private set
    var total by mutableIntStateOf(0)
        private set
    var feedLoaded by mutableStateOf(false)
        private set
    var chromeVisible by mutableStateOf(true)
        private set
    val captions = mutableStateMapOf<String, String?>()
    private val quarterTurns = mutableStateMapOf<String, Int>()
    private var feedFailed by mutableStateOf(false)
    private var reachedEnd = false
    private var loadingMore = false
    private val feed: MediaFeed? by lazy { if (request.useChatFeed) request.chatId?.let(source::newFeed) else null }

    val initialId: String = items.getOrNull(index)?.id.orEmpty()
    val sourceName: String? = request.sourceName?.trim()?.ifEmpty { null }
    val current: ViewerMedia? get() = items.getOrNull(index)

    val feedPending: Boolean
        get() = !feedLoaded && !feedFailed && request.useChatFeed && request.chatId != null &&
            items.getOrNull(index)?.let { mediaFeedKey(it.messageId, it.media) } != null

    val position: Int get() = if (feedLoaded) total - index else items.size - index
    val count: Int get() = if (feedLoaded) total else items.size

    fun turnsOf(id: String): Int = quarterTurns[id] ?: 0

    /**
     * A quarter turn counter-clockwise, which is what the button's icon shows — for a photo
     * and a video alike. Photos used to turn clockwise under the counter-clockwise icon.
     */
    fun rotate() {
        val item = current ?: return
        quarterTurns[item.id] = (turnsOf(item.id) + COUNTER_CLOCKWISE) % 4
    }

    fun toggleChrome() {
        chromeVisible = !chromeVisible
    }

    fun onPageShown(page: Int) {
        if (page !in items.indices) return
        index = page
    }

    val wantsMore: Boolean get() = feedLoaded && !reachedEnd && index >= items.size - PREFETCH_THRESHOLD

    suspend fun loadFeed() {
        val feed = feed ?: return
        val anchor = current ?: return
        val key = mediaFeedKey(anchor.messageId, anchor.media) ?: return
        val snapshot = try {
            feed.find(key, anchor.time)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        if (snapshot == null) {
            feedFailed = true
            return
        }
        if (!adopt(snapshot)) feedFailed = true
    }

    suspend fun loadMore() {
        val feed = feed ?: return
        if (loadingMore || reachedEnd || !feedLoaded) return
        loadingMore = true
        try {
            val snapshot = feed.loadMore()
            if (!adopt(snapshot)) {
                total = snapshot.total
                reachedEnd = snapshot.reachedEnd
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
        } finally {
            loadingMore = false
        }
    }

    suspend fun resolveCaption(item: ViewerMedia) {
        if (captions.containsKey(item.id)) return
        val chatId = request.chatId
        captions[item.id] = if (chatId == null) item.caption else source.caption(chatId, item.caption)
    }

    suspend fun videoSources(item: ViewerMedia): Map<String, String> {
        val chatId = request.chatId ?: return emptyMap()
        return source.videoSources(chatId, item.messageId, item.media)
    }

    fun senderName(item: ViewerMedia): String = sourceName ?: source.senderName(item.senderId).orEmpty()

    /**
     * Takes the feed's pages when the current one is among them; false when it is not. A page
     * already shown keeps its own media: the feed names the same picture by another address,
     * and swapping it would load the photo on screen again behind a black page.
     */
    private fun adopt(snapshot: MediaFeedSnapshot): Boolean {
        val currentId = current?.id ?: return false
        val shown = items.associateBy { it.id }
        val pages = feedViewerItems(snapshot.items).map { shown[it.id] ?: it }
        val at = pages.indexOfFirst { it.id == currentId }
        if (at == -1) return false
        val moves = at != index
        items = pages
        index = at
        total = snapshot.total
        reachedEnd = snapshot.reachedEnd
        feedLoaded = true
        if (moves) pagerGeneration++
        return true
    }

    private companion object {
        const val PREFETCH_THRESHOLD = 3

        /** Three clockwise quarter turns: `rotationZ` turns clockwise for positive angles. */
        const val COUNTER_CLOCKWISE = 3
    }
}
