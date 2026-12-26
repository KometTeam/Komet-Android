package pw.komet.app.data.chats

import kolibri.sdk.CommentAuthor
import kolibri.sdk.Ksdk
import kolibri.sdk.ParseMode
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire

data class CommentThread(val chatId: Long, val postId: Long)

interface CommentSource {
    suspend fun counts(chatId: Long, postIds: List<Long>): Map<Long, Int>
    suspend fun subscribe(thread: CommentThread, enabled: Boolean)
    suspend fun history(thread: CommentThread, from: Long, forward: Int): List<ContentMessagePayload>
    suspend fun send(thread: CommentThread, cid: Long, text: String, replyTo: Long?, asChannel: Boolean?): ContentMessagePayload
    suspend fun edit(thread: CommentThread, id: Long, text: String): ContentMessagePayload
    suspend fun delete(thread: CommentThread, id: Long): Boolean
    suspend fun react(thread: CommentThread, id: Long, emoji: String?): ReactionInfoPayload
}

class SdkComments(private val sdk: SdkCalls) : CommentSource {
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

    override suspend fun edit(thread: CommentThread, id: Long, text: String): ContentMessagePayload =
        SdkWire.message(sdk.run { messagesCommentEditText(thread.chatId, thread.postId, id, text) }.message)

    override suspend fun delete(thread: CommentThread, id: Long): Boolean {
        val receipt = sdk.run {
            messagesCommentDelete(thread.chatId, thread.postId, longArrayOf(id), Ksdk.DELETE_FOR_EVERYONE)
        }
        return id.toString() in receipt.deletedIds
    }

    override suspend fun react(thread: CommentThread, id: Long, emoji: String?): ReactionInfoPayload {
        val receipt = sdk.run {
            if (emoji == null) messagesCommentRemoveReaction(thread.chatId, thread.postId, id)
            else messagesCommentSetReaction(thread.chatId, thread.postId, id, emoji)
        }
        return SdkMessageActions.reactions(receipt.reactionInfo)
    }
}
