package pw.komet.app.frontend.chats.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pw.komet.app.backend.Api
import pw.komet.app.backend.sdk.SdkCalls

/** A message that mentions the account: its id and time. */
data class MentionTarget(val messageId: Long, val time: Long)

fun interface MentionSource {
    suspend fun mentions(chatId: Long, anchor: Long): List<MentionTarget>
}

class SdkMentions(private val sdk: SdkCalls) : MentionSource {
    override suspend fun mentions(chatId: Long, anchor: Long): List<MentionTarget> =
        sdk.run { messagesLastMentions(chatId, anchor) }.items.mapNotNull { message ->
            val id = message.id.value.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            MentionTarget(id, message.time?.toLongOrNull() ?: (id shr 16))
        }
}

/**
 * The "@" over the page-down button (Telegram's mentions button; deviation: the original has none):
 * the chat row names its latest mention of the account (`lastMentionMessageId`), and when that is
 * newer than the read mark the chat opened with, `messagesLastMentions` lists the mentions around
 * it. The unread ones are visited oldest first, one a tap; once all are, the button goes. When the
 * list cannot be had, the latest mention alone is offered. Main thread only.
 */
class MentionJumps(
    private val scope: CoroutineScope,
    private val chatId: Long,
    private val source: MentionSource,
) {
    var pending by mutableStateOf<List<MentionTarget>>(emptyList())
        private set
    private var primedFor = 0L
    private val visited = HashSet<Long>()

    fun prime(latest: Long, readMark: Long) {
        if (latest <= 0 || latest == primedFor) return
        primedFor = latest
        val fallback = MentionTarget(latest, latest shr 16)
        if (fallback.time <= readMark || latest in visited) return
        scope.launch {
            val listed = try {
                Api.authorized.first { it }
                source.mentions(chatId, latest)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            pending = unread(listed.ifEmpty { listOf(fallback) }, readMark)
        }
    }

    /** The next mention to show, taken off the list. */
    fun next(): MentionTarget? {
        val target = pending.firstOrNull() ?: return null
        visited += target.messageId
        pending = pending.drop(1)
        return target
    }

    private fun unread(targets: List<MentionTarget>, readMark: Long): List<MentionTarget> =
        targets.filter { it.time > readMark && it.messageId !in visited }
            .distinctBy { it.messageId }
            .sortedBy { it.time }
}
