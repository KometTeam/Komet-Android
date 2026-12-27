package pw.komet.app.frontend.chats.chat

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pw.komet.app.backend.Api
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.data.chats.SdkMessageActions

/** How many times each post of a channel was seen; posts the server names nothing for are left out. */
fun interface PostViewsSource {
    suspend fun views(chatId: Long, messageIds: List<Long>): Map<Long, Long>
}

class SdkPostViews(private val sdk: SdkCalls) : PostViewsSource {
    override suspend fun views(chatId: Long, messageIds: List<Long>): Map<Long, Long> =
        sdk.run { messagesStats(chatId, messageIds.toLongArray()) }.items.mapNotNull { item ->
            val id = item.messageId.toLongOrNull() ?: return@mapNotNull null
            item.views?.let { id to it }
        }.toMap()
}

/** Posts' reactions, which a channel's history leaves out; posts the server names none for are left out. */
fun interface PostReactionsSource {
    suspend fun reactions(chatId: Long, messageIds: List<Long>): Map<Long, ReactionInfoPayload>
}

class SdkPostReactions(private val sdk: SdkCalls) : PostReactionsSource {
    override suspend fun reactions(chatId: Long, messageIds: List<Long>): Map<Long, ReactionInfoPayload> =
        sdk.run { messagesGetReactionsMany(chatId, messageIds.toLongArray()) }.reactions.mapNotNull { (id, info) ->
            val messageId = id.toLongOrNull() ?: return@mapNotNull null
            info?.let { messageId to SdkMessageActions.reactions(it) }
        }.toMap()
}

/**
 * The original's `ChannelViews`: each post's counter is asked for as its bubble shows, gathered
 * for 300 ms and sent 50 at a time (`messagesStats`). Deviation: a post is asked once per opened
 * chat, not again after a minute — the SDK has no read-only form, so every ask counts a view.
 * A refusal stops asking for the rest of the chat. Main thread only.
 * The same posts' reactions are asked in one request after their counters (MAX's 180 for the posts
 * it shows, `messagesGetReactionsMany`) and handed to [storeReactions]; a refusal there stops only
 * the reactions.
 */
class PostViews(
    private val scope: CoroutineScope,
    private val chatId: Long,
    private val source: PostViewsSource,
    private val reactions: PostReactionsSource? = null,
    private val storeReactions: suspend (Long, ReactionInfoPayload) -> Unit = { _, _ -> },
) {
    private var reactionsRefused = false
    private val stopped get() = refused && (reactions == null || reactionsRefused)
    private val counts = mutableStateMapOf<Long, Long>()
    private val asked = HashSet<Long>()
    private val queue = LinkedHashSet<Long>()
    private var flush: Job? = null
    private var refused = false

    fun of(messageId: String): Long? = messageId.toLongOrNull()?.let { counts[it] }

    fun want(messageId: String) {
        val id = messageId.toLongOrNull()?.takeIf { it > 0 } ?: return
        if (stopped || !asked.add(id)) return
        queue += id
        if (flush == null) flush = scope.launch { drain() }
    }

    private suspend fun drain() {
        try {
            while (queue.isNotEmpty() && !stopped) {
                delay(BATCH_DELAY_MILLIS)
                val batch = queue.take(BATCH_SIZE)
                queue.removeAll(batch.toSet())
                Api.authorized.first { it }
                if (!refused) {
                    try {
                        counts.putAll(source.views(chatId, batch))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        refused = true
                    }
                }
                askReactions(batch)
                if (stopped) queue.clear()
            }
        } finally {
            flush = null
        }
    }

    private suspend fun askReactions(batch: List<Long>) {
        val source = reactions ?: return
        if (reactionsRefused) return
        val found = try {
            source.reactions(chatId, batch)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            reactionsRefused = true
            return
        }
        for (id in batch) found[id]?.let { storeReactions(id, it) }
    }

    companion object {
        const val BATCH_DELAY_MILLIS = 300L
        const val BATCH_SIZE = 50
    }
}

/** A channel's counters for the bubbles' meta, provided by its chat screen. */
val LocalPostViews = staticCompositionLocalOf<PostViews?> { null }

/** The original's `formatCompactCount`: 999, 1K, 1,2K, 12,3K, 1,5M — one decimal, dropped when it is zero. */
fun compactCount(count: Long): String {
    if (count < 1000) return count.toString()
    val units = listOf("K", "M", "B")
    var scaled = count / 1000.0
    var unit = 0
    while (unit < units.size - 1 && Math.round(scaled * 10) >= 10_000) {
        scaled /= 1000
        unit++
    }
    val tenths = Math.round(scaled * 10)
    val whole = tenths / 10
    val fraction = tenths % 10
    return if (fraction == 0L) "$whole${units[unit]}" else "$whole,$fraction${units[unit]}"
}
