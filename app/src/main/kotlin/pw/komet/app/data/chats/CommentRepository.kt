package pw.komet.app.data.chats

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.backend.Api
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.core.coroutines.surviving
import pw.komet.app.data.media.CommentMedia

class CommentRepository(
    private val accountScope: CoroutineScope,
    private val source: CommentSource,
    private val authorized: StateFlow<Boolean> = Api.authorized,
    private val pushes: Flow<ServerPush> = Api.pushes,
) {
    private val subscriptionLock = Mutex()

    suspend fun counts(chatId: Long, postIds: List<Long>) = source.counts(chatId, postIds)

    fun updates(thread: CommentThread): Flow<ServerPush.CommentEvent> =
        pushes.filterIsInstance<ServerPush.CommentEvent>()
            .filter { it.chatId == thread.chatId && it.postId == thread.postId }

    suspend fun follow(thread: CommentThread, onReady: suspend () -> Unit) {
        try {
            authorized.collectLatest { online ->
                if (!online) return@collectLatest
                subscriptionLock.withLock {
                    surviving("subscribe to comments") { source.subscribe(thread, true) }
                }
                onReady()
            }
        } finally {
            accountScope.launch(start = CoroutineStart.UNDISPATCHED) {
                subscriptionLock.withLock {
                    if (authorized.value) surviving("unsubscribe from comments") { source.subscribe(thread, false) }
                }
            }
        }
    }

    suspend fun history(thread: CommentThread, from: Long) = source.history(thread, from, PAGE_SIZE)

    suspend fun send(
        thread: CommentThread, cid: Long, text: String, replyTo: Long?, asChannel: Boolean?, transfer: CommentTransfer,
    ) = source.send(thread, cid, text, replyTo, asChannel, transfer)

    suspend fun sendMedia(
        thread: CommentThread, cid: Long, media: List<CommentMedia>, caption: String, asChannel: Boolean?, transfer: CommentTransfer,
    ) = source.sendMedia(thread, cid, media, caption, asChannel, transfer)

    suspend fun sendSticker(
        thread: CommentThread, cid: Long, stickerId: Long, asChannel: Boolean?, transfer: CommentTransfer,
    ) = source.sendSticker(thread, cid, stickerId, asChannel, transfer)

    suspend fun edit(thread: CommentThread, id: Long, text: String) = source.edit(thread, id, text)

    suspend fun delete(thread: CommentThread, id: Long) {
        if (!source.delete(thread, id)) throw ApiException(ApiError.Rejected("delete"))
    }

    suspend fun deleteByUser(thread: CommentThread, userId: Long, messageId: Long) =
        source.deleteByUser(thread, userId, messageId)

    suspend fun react(thread: CommentThread, id: Long, emoji: String?) = source.react(thread, id, emoji)

    companion object {
        const val PAGE_SIZE = 50
    }
}
