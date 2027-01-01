package pw.komet.app.data.chats

import pw.komet.app.core.database.markDeletedAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.core.database.KometDatabase

/** MSG_SEND (64) with a FORWARD link, pulled out so the answer handling is testable. */
fun interface ForwardSender {
    suspend fun forward(
        targetChatId: Long,
        sourceChatId: Long,
        messageId: Long,
    ): ContentMessagePayload?
}

/** MSG_EDIT (67) and MSG_DELETE (66). The truth still arrives as a push; this only asks. */
class MessageActionRepository(
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val database: KometDatabase,
    private val chats: ChatRepository,
    private val forwardSender: ForwardSender,
    private val source: MessageActionSource,
) {
    private val messages = database.messages()

    /**
     * The row is updated locally right away so the bubble does not sit stale while the
     * server confirms; the NOTIF_MESSAGE that follows overwrites it with the real thing.
     */
    suspend fun edit(
        chatId: Long,
        messageId: String,
        text: String,
        elements: List<MessageElementPayload> = emptyList(),
    ): ApiError? {
        val id = messageId.toLongOrNull() ?: return ApiError.MalformedResponse
        val answer = runCatching { source.edit(chatId, id, text, elements) }
        answer.exceptionOrNull()?.let { if (it is kotlin.coroutines.cancellation.CancellationException) throw it else return it.asApiError() }
        val edited = answer.getOrNull()
        val stored = messages.byId(accountId, messageId)
        if (edited != null) {
            ChatEntityMapper.toMessageEntity(edited, accountId, chatId)?.let { messages.upsert(listOf(it)) }
            chats.messageEdited(chatId, edited)
        } else if (stored != null) {
            val payload = ChatEntityMapper.toMessagePayload(stored)
                .copy(text = text, status = "EDITED", elements = elements)
            ChatEntityMapper.toMessageEntity(payload, accountId, chatId)
                ?.let { messages.upsert(listOf(it)) }
            chats.messageEdited(chatId, payload)
        }
        return null
    }

    /**
     * MSG_SEND_CALLBACK (118), tried once and never again by itself: a press lost on the way may
     * already have reached the bot. The bot's line comes as NOTIF 143.
     */
    suspend fun sendCallback(
        chatId: Long,
        messageId: String,
        callbackId: String,
        payload: String?,
        type: String = "CALLBACK",
        row: Int = 0,
        column: Int = 0,
    ): ButtonPress {
        val id = messageId.toLongOrNull() ?: return ButtonPress.Stale
        return try {
            source.callback(chatId, id, callbackId, payload, type, row, column)
            ButtonPress.Pressed
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (pw.komet.app.BuildConfig.DEBUG) android.util.Log.w("KometBot", "a bot button was not pressed: ${e.asApiError()}")
            ButtonPress.of(e)
        }
    }

    suspend fun delete(chatId: Long, messageIds: List<String>, forEveryone: Boolean): ApiError? {
        val ids = messageIds.mapNotNull(String::toLongOrNull)
        if (ids.isEmpty()) return ApiError.MalformedResponse
        val answer = runCatching { source.delete(chatId, ids, forEveryone) }
        answer.exceptionOrNull()?.let { if (it is kotlin.coroutines.cancellation.CancellationException) throw it else return it.asApiError() }
        val confirmed = answer.getOrThrow().map(Long::toString).toSet()
        val deleted = messageIds.filter { it.toLongOrNull()?.toString() in confirmed }
        if (deleted.isEmpty()) return ApiError.MalformedResponse
        messages.markDeletedAll(accountId, deleted)
        chats.messagesDeleted(chatId, deleted)
        return null
    }

    /**
     * MSG_SEND (64) with a FORWARD link, one request per message, oldest first so they
     * land in the target chat in the order they were written. Not routed through the
     * outbox: it stores text sends, and a forward carries a source instead.
     */
    /**
     * Stops at the first that fails, [onSent] hearing how many went before it, so a retry goes
     * on from there: it used to skip the failed one, send the rest, and a retry then sent every
     * message again — the ones already there twice, and out of order.
     */
    suspend fun forward(
        targetChatId: Long,
        sourceChatId: Long,
        messageIds: List<Long>,
        onSent: (Int) -> Unit = {},
    ): ApiError? {
        messageIds.forEachIndexed { index, messageId ->
            val sent = runCatching { forwardSender.forward(targetChatId, sourceChatId, messageId) }
            val message = sent.getOrNull()
                ?: return sent.exceptionOrNull()?.asApiError() ?: ApiError.MalformedResponse
            store(targetChatId, message)
            onSent(index + 1)
        }
        return null
    }

    /** The copies "forward without the sender" would send, or null when any of [messageIds] cannot be copied. */
    suspend fun copiesOf(messageIds: List<Long>): List<MessageCopy>? = messageIds.map { id ->
        val stored = database.messages().byId(accountId, id.toString()) ?: return null
        val payload = runCatching { ProtocolJson.parseToJsonElement(stored.payload) as? JsonObject }.getOrNull() ?: return null
        MessageCopy.of(payload)?.from(stored.chatId, id) ?: return null
    }

    /**
     * The original's `sendMessageCopy`: MSG_SEND (64) with the copy as a message of the
     * account's own, no FORWARD link — the recipient sees no sender. Stored as a forward's
     * answer is; null on success.
     */
    suspend fun sendCopy(chatId: Long, copy: MessageCopy): ApiError? = try {
        val message = source.copy(chatId, copy)
        message?.let { store(chatId, it) }
        if (message == null) ApiError.MalformedResponse else null
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        e.asApiError()
    }

    /**
     * The sender gets its own message in the MSG_SEND answer, not as a push, so a forward
     * that is not stored here shows up only after the chat is reopened.
     */
    private suspend fun store(chatId: Long, message: ContentMessagePayload) {
        ChatEntityMapper.toMessageEntity(message, accountId, chatId)
            ?.let { messages.upsert(listOf(it)) }
        chats.applyIncomingMessage(chatId, message, incrementUnread = false)
        chats.markChatReadLocal(chatId, message.resolvedTime)
    }

    /**
     * The original's `sendBotStart`: MSG_SEND (64) with a CONTROL attach `{event: "botStarted",
     * startPayload}` — what a bot's Start button and a `?start=` link send. The answer is the
     * account's own message, stored as a forward's is.
     */
    suspend fun startBot(chatId: Long, startPayload: String?): ApiError? = try {
        val message = source.startBot(chatId, startPayload)
        if (message == null) ApiError.MalformedResponse else {
            chats.setBotSuspended(chatId, false)
            store(chatId, message)
            null
        }
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        e.asApiError()
    }

    fun deleteLocally(messageIds: List<String>) {
        scope.launch { messages.markDeletedAll(accountId, messageIds) }
    }

    /** MSG_REACTION (178). The server answers with the whole counter set, not a delta. */
    fun react(chatId: Long, messageId: String, emoji: String) {
        val id = messageId.toLongOrNull() ?: return
        scope.launch {
            val info = runCatching { source.react(chatId, id, emoji) }.getOrElse { return@launch }
            storeReactions(chatId, messageId, info)
        }
    }

    /** MSG_CANCEL_REACTION (179). */
    fun cancelReaction(chatId: Long, messageId: String) {
        val id = messageId.toLongOrNull() ?: return
        scope.launch {
            val info = runCatching { source.cancelReaction(chatId, id) }.getOrElse { return@launch }
            storeReactions(chatId, messageId, info)
        }
    }

    /** MSG_GET_DETAILED_REACTIONS (181): who reacted with what. */
    suspend fun detailedReactions(chatId: Long, messageId: String): Map<Long, String> {
        val id = messageId.toLongOrNull() ?: return emptyMap()
        return runCatching { source.reactionAuthors(chatId, id) }.getOrElse { if (it is kotlin.coroutines.cancellation.CancellationException) throw it else emptyMap() }
    }

    /**
     * Reactions live inside the stored message payload, the same place the server puts
     * them, so history and pushes keep overwriting one representation.
     */
    suspend fun storeReactions(chatId: Long, messageId: String, info: ReactionInfoPayload?, ownKnown: Boolean = true) {
        val stored = messages.byId(accountId, messageId) ?: return
        val current = ChatEntityMapper.toMessagePayload(stored)
        val merged = if (ownKnown) info else info?.copy(yourReaction = current.reactionInfo?.yourReaction)
        val payload = current.withReactions(merged)
        ChatEntityMapper.toMessageEntity(payload, accountId, chatId)
            ?.let { messages.upsert(listOf(it)) }
    }

    private fun ContentMessagePayload.withReactions(info: ReactionInfoPayload?) =
        copy(reactionInfo = info)

}

/** How a bot's button press ended; none of the failures is retried. */
enum class ButtonPress {
    Pressed,

    /** Not sent: the keyboard no longer holds that button, or it is of another kind. */
    Stale,

    /** Not sent, or refused by the server. */
    Failed,

    /** Sent, with no answer: the bot may have it. */
    Unconfirmed,
    ;

    companion object {
        fun of(failure: Throwable): ButtonPress {
            val api = failure as? pw.komet.app.backend.ApiException ?: return Failed
            if (api.unknownDelivery || api.error == pw.komet.app.backend.ApiError.Timeout) return Unconfirmed
            val code = (api.error as? pw.komet.app.backend.ApiError.Rejected)?.code
            return if (code == "not_found" || code == "configuration") Stale else Failed
        }
    }
}
