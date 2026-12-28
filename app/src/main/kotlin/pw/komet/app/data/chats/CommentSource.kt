package pw.komet.app.data.chats

import android.content.Context
import kolibri.sdk.CommentAuthor
import kolibri.sdk.Ksdk
import kolibri.sdk.ParseMode
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.media.PickedMediaStore

data class CommentThread(val chatId: Long, val postId: Long)

class CommentTransfer(val onProgress: (List<Float>) -> Unit) {
    private var stopped = false
    private var stopper: (() -> Boolean)? = null

    @Synchronized
    fun <T> start(create: () -> T, cancel: (T) -> Boolean): T {
        if (stopped) throw CancellationException()
        check(stopper == null)
        val operation = create()
        stopper = { cancel(operation) }
        return operation
    }

    @Synchronized
    fun cancel(): Boolean {
        if (stopped || stopper?.invoke() == false) return false
        stopped = true
        return true
    }
}

interface CommentSource {
    suspend fun counts(chatId: Long, postIds: List<Long>): Map<Long, Int>
    suspend fun subscribe(thread: CommentThread, enabled: Boolean)
    suspend fun history(thread: CommentThread, from: Long, forward: Int): List<ContentMessagePayload>
    suspend fun send(thread: CommentThread, cid: Long, text: String, replyTo: Long?, asChannel: Boolean?): ContentMessagePayload
    suspend fun sendMedia(
        thread: CommentThread, cid: Long, media: List<CommentMedia>, caption: String, asChannel: Boolean?, transfer: CommentTransfer,
    ): ContentMessagePayload
    suspend fun sendSticker(thread: CommentThread, cid: Long, stickerId: Long, asChannel: Boolean?): ContentMessagePayload
    suspend fun edit(thread: CommentThread, id: Long, text: String): ContentMessagePayload
    suspend fun delete(thread: CommentThread, id: Long): Boolean
    suspend fun deleteByUser(thread: CommentThread, userId: Long, messageId: Long)
    suspend fun react(thread: CommentThread, id: Long, emoji: String?): ReactionInfoPayload
}

internal fun commentMediaData(attachments: List<Pair<CommentMedia.Kind, String>>, caption: String, asChannel: Boolean?) =
    buildJsonObject {
        require(attachments.size in 1..CommentMedia.MAX_ITEMS)
        putJsonArray("attachments") {
            attachments.forEach { (kind, path) -> addJsonObject { put(kind.name.lowercase(), path) } }
        }
        if (caption.isNotEmpty()) put("caption", caption)
        if (asChannel != null) put("author", if (asChannel) "channel" else "user")
    }.toString()

internal fun commentStickerData(stickerId: Long, asChannel: Boolean) = buildJsonObject {
    put("sticker_id", stickerId)
    put("author", if (asChannel) "channel" else "user")
}.toString()

class SdkComments(private val sdk: SdkCalls, private val context: Context) : CommentSource {
    override suspend fun counts(chatId: Long, postIds: List<Long>): Map<Long, Int> =
        sdk.run { messagesCommentCounts(chatId, postIds.toLongArray()) }.items.mapNotNull { item ->
            val id = item.postId.toLongOrNull() ?: return@mapNotNull null
            id to (item.total ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        }.toMap()

    override suspend fun subscribe(thread: CommentThread, enabled: Boolean) {
        val result = sdk.run { chatsSetServerSubscription(thread.chatId, thread.postId, if (enabled) 1 else 0) }
        if (!result.accepted) throw ApiException(ApiError.Rejected("subscription"))
    }

    override suspend fun history(thread: CommentThread, from: Long, forward: Int): List<ContentMessagePayload> =
        SdkWire.history(sdk.run { messagesCommentHistoryForward(thread.chatId, thread.postId, from, forward) }.items)

    override suspend fun send(thread: CommentThread, cid: Long, text: String, replyTo: Long?, asChannel: Boolean?): ContentMessagePayload {
        val author = when (asChannel) {
            null -> CommentAuthor.Auto
            true -> CommentAuthor.Channel
            false -> CommentAuthor.User
        }
        val receipt = sdk.run { sendComment(thread.chatId, thread.postId, text, author, ParseMode.PLAIN, replyTo, cid) }
        return SdkWire.message(receipt.message)
    }

    override suspend fun sendMedia(
        thread: CommentThread,
        cid: Long,
        media: List<CommentMedia>,
        caption: String,
        asChannel: Boolean?,
        transfer: CommentTransfer,
    ) = PickedMediaStore.withCommentUpload(context, media) { paths ->
        val data = commentMediaData(paths, caption, asChannel)
        val receipt = sdk.run(
            operation = {
                transfer.start(
                    create = { messagesCommentSendMedia(thread.chatId, thread.postId, cid, data) },
                    cancel = { it.stopBeforeSend() },
                )
            },
            watch = { reportSendProgress(it, paths.size, transfer.onProgress) },
        )
        SdkWire.message(receipt.message)
    }

    override suspend fun sendSticker(thread: CommentThread, cid: Long, stickerId: Long, asChannel: Boolean?): ContentMessagePayload {
        val receipt = sdk.run {
            if (asChannel == null) messagesCommentSendSticker(thread.chatId, thread.postId, cid, stickerId)
            else messagesCommentSend(thread.chatId, thread.postId, cid, commentStickerData(stickerId, asChannel))
        }
        return SdkWire.message(receipt.message)
    }

    override suspend fun edit(thread: CommentThread, id: Long, text: String): ContentMessagePayload =
        SdkWire.message(sdk.run { messagesCommentEditText(thread.chatId, thread.postId, id, text) }.message)

    override suspend fun delete(thread: CommentThread, id: Long): Boolean {
        val receipt = sdk.run {
            messagesCommentDelete(thread.chatId, thread.postId, longArrayOf(id), Ksdk.DELETE_FOR_EVERYONE)
        }
        return id.toString() in receipt.deletedIds
    }

    override suspend fun deleteByUser(thread: CommentThread, userId: Long, messageId: Long) =
        sdk.run { messagesDeleteUserMessages(thread.chatId, userId, thread.postId, messageId) }

    override suspend fun react(thread: CommentThread, id: Long, emoji: String?): ReactionInfoPayload {
        val receipt = sdk.run {
            if (emoji == null) messagesCommentRemoveReaction(thread.chatId, thread.postId, id)
            else messagesCommentSetReaction(thread.chatId, thread.postId, id, emoji)
        }
        return SdkMessageActions.reactions(receipt.reactionInfo)
    }
}
