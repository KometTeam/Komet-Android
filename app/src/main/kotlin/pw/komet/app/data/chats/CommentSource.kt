package pw.komet.app.data.chats

import android.content.Context
import kolibri.sdk.CommentAuthor
import kolibri.sdk.KolibriClient
import kolibri.sdk.Ksdk
import kolibri.sdk.Operation
import kolibri.sdk.ParseMode
import kolibri.sdk.SendReceipt
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkRuntime
import pw.komet.app.backend.sdk.SdkWire
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.media.PickedMediaStore

data class CommentThread(val chatId: Long, val postId: Long)

class CommentTransfer(val onProgress: (List<Float>) -> Unit) {
    private val gate = SendGate()
    fun <T> start(create: () -> T, cancel: (T) -> Boolean): T = gate.stopWith(create, cancel)
    fun cancel(): Boolean = gate.cancel()
}

interface CommentSource {
    suspend fun counts(chatId: Long, postIds: List<Long>): Map<Long, Int>
    suspend fun subscribe(thread: CommentThread, enabled: Boolean)
    suspend fun history(thread: CommentThread, from: Long, forward: Int): List<ContentMessagePayload>
    suspend fun send(
        thread: CommentThread, cid: Long, text: String, replyTo: Long?, asChannel: Boolean?, transfer: CommentTransfer,
    ): ContentMessagePayload
    suspend fun sendMedia(
        thread: CommentThread, cid: Long, media: List<CommentMedia>, caption: String, asChannel: Boolean?, transfer: CommentTransfer,
    ): ContentMessagePayload
    suspend fun sendSticker(
        thread: CommentThread, cid: Long, stickerId: Long, asChannel: Boolean?, transfer: CommentTransfer,
    ): ContentMessagePayload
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

internal suspend fun awaitCommentSession(state: StateFlow<Int>) {
    state.first { it != Ksdk.STATE_IDLE && it != Ksdk.STATE_FAILED && it != Ksdk.STATE_DISCONNECTED }
}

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

    private suspend fun sendCommentOperation(
        transfer: CommentTransfer,
        files: Int = 0,
        create: KolibriClient.() -> Operation<SendReceipt>,
    ): ContentMessagePayload {
        awaitCommentSession(SdkRuntime.state)
        val receipt = sdk.run(
            operation = { transfer.start({ create() }, { it.stopBeforeSend() }) },
            watch = if (files == 0) null else { operation -> reportSendProgress(operation, files, transfer.onProgress) },
        )
        return SdkWire.message(receipt.message)
    }

    override suspend fun send(
        thread: CommentThread, cid: Long, text: String, replyTo: Long?, asChannel: Boolean?, transfer: CommentTransfer,
    ): ContentMessagePayload {
        val author = when (asChannel) {
            null -> CommentAuthor.Auto
            true -> CommentAuthor.Channel
            false -> CommentAuthor.User
        }
        return sendCommentOperation(transfer) {
            sendComment(thread.chatId, thread.postId, text, author, ParseMode.PLAIN, replyTo, cid)
        }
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
        sendCommentOperation(transfer, paths.size) {
            messagesCommentSendMedia(thread.chatId, thread.postId, cid, data)
        }
    }

    override suspend fun sendSticker(
        thread: CommentThread, cid: Long, stickerId: Long, asChannel: Boolean?, transfer: CommentTransfer,
    ): ContentMessagePayload =
        sendCommentOperation(transfer) {
            if (asChannel == null) messagesCommentSendSticker(thread.chatId, thread.postId, cid, stickerId)
            else messagesCommentSend(thread.chatId, thread.postId, cid, commentStickerData(stickerId, asChannel))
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
