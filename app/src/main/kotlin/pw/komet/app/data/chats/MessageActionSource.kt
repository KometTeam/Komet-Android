package pw.komet.app.data.chats

import kolibri.sdk.Ksdk
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.backend.protocol.ReactionCounterPayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkDraft
import pw.komet.app.backend.sdk.SdkWire

/**
 * What is done to messages already sent: edit, delete, copy, start a bot, reactions. Failures are
 * thrown as `ApiException`. An edit answers with the edited message when the server names it.
 */
interface MessageActionSource {
    suspend fun edit(chatId: Long, messageId: Long, text: String, elements: List<MessageElementPayload>): ContentMessagePayload?

    /** The ids the server confirmed. */
    suspend fun delete(chatId: Long, messageIds: List<Long>, forEveryone: Boolean): List<Long>

    suspend fun copy(chatId: Long, copy: MessageCopy): ContentMessagePayload?

    suspend fun startBot(chatId: Long, startPayload: String?): ContentMessagePayload?

    suspend fun react(chatId: Long, messageId: Long, emoji: String): ReactionInfoPayload?

    suspend fun cancelReaction(chatId: Long, messageId: Long): ReactionInfoPayload?

    /** Who reacted with what, by user id. */
    suspend fun reactionAuthors(chatId: Long, messageId: Long): Map<Long, String>

    /**
     * A bot's callback button: [type] is the button's own, [row] and [column] its place in the
     * server's keyboard. The bot's line, if any, comes apart as NOTIF 143.
     */
    suspend fun callback(chatId: Long, messageId: Long, callbackId: String, payload: String?, type: String, row: Int, column: Int)
}

class SdkForwardSender(private val sdk: SdkCalls) : ForwardSender {
    override suspend fun forward(targetChatId: Long, sourceChatId: Long, messageId: Long): ContentMessagePayload? {
        val receipt = sdk.run { messagesForward(Ksdk.SEND_TARGET_CHAT, targetChatId, sourceChatId, messageId, System.currentTimeMillis()) }
        return SdkWire.decode(receipt.message.rawMsgpackHex, ContentMessagePayload.serializer())
    }
}

/**
 * The same through the SDK. A dialog's bot is the peer (chat id xor [accountId]). A copy is made
 * by the SDK from the source message on the server, so it needs the stored message's place.
 * Reactions come back as the server's `reactionInfo` when the SDK keeps it, else rebuilt.
 */
class SdkMessageActions(private val sdk: SdkCalls, private val accountId: Long) : MessageActionSource {
    override suspend fun edit(chatId: Long, messageId: Long, text: String, elements: List<MessageElementPayload>): ContentMessagePayload? {
        val receipt = sdk.run { messagesEditFormatted(chatId, messageId, SdkDraft.formattedJson(text, elements)) }
        return SdkWire.decode(receipt.message.rawMsgpackHex, ContentMessagePayload.serializer())
    }

    override suspend fun delete(chatId: Long, messageIds: List<Long>, forEveryone: Boolean): List<Long> {
        val scope = if (forEveryone) Ksdk.DELETE_FOR_EVERYONE else Ksdk.DELETE_FOR_ME
        val receipt = sdk.run { messagesDeleteMany(chatId, messageIds.distinct().toLongArray(), scope) }
        return receipt.deletedIds.mapNotNull(String::toLongOrNull)
    }

    override suspend fun copy(chatId: Long, copy: MessageCopy): ContentMessagePayload? {
        val source = copy.source ?: throw ApiException(ApiError.MalformedResponse)
        val receipt = sdk.run { messagesCopy(chatId, source.chatId, source.messageId, System.currentTimeMillis()) }
        return SdkWire.decode(receipt.message.rawMsgpackHex, ContentMessagePayload.serializer())
    }

    override suspend fun startBot(chatId: Long, startPayload: String?): ContentMessagePayload? {
        val input = buildJsonObject {
            put("bot_id", (chatId xor accountId).toString())
            put("client_id", System.currentTimeMillis().toString())
            startPayload?.let { put("start_payload", it) }
        }.toString()
        return SdkWire.decode(sdk.run { startBot(input) }.message.rawMsgpackHex, ContentMessagePayload.serializer())
    }

    override suspend fun react(chatId: Long, messageId: Long, emoji: String): ReactionInfoPayload =
        reactions(sdk.run { messagesSetReaction(chatId, messageId, emoji) }.reactionInfo)

    override suspend fun cancelReaction(chatId: Long, messageId: Long): ReactionInfoPayload =
        reactions(sdk.run { messagesRemoveReaction(chatId, messageId) }.reactionInfo)

    override suspend fun reactionAuthors(chatId: Long, messageId: Long): Map<Long, String> =
        sdk.run { messagesReactionAuthors(chatId, messageId, AUTHORS) }.reactions.orEmpty().mapNotNull { entry ->
            val user = entry.userId.toLongOrNull()?.takeIf { it != 0L } ?: return@mapNotNull null
            entry.reaction.takeIf { it.isNotEmpty() }?.let { user to it }
        }.toMap()

    /**
     * Pressed only while the server's keyboard still has [callbackId] and the button at [row] and
     * [column] still has [payload]; otherwise the SDK refuses (`not_found`) and nothing is pressed.
     */
    override suspend fun callback(chatId: Long, messageId: Long, callbackId: String, payload: String?, type: String, row: Int, column: Int) {
        val outcome = if (type == REQUEST_CONTACT) {
            sdk.run { messagesShareContactWithBot(chatId, messageId, callbackId, payload.orEmpty(), row, column) }
        } else {
            sdk.run { messagesPressBotButtonChecked(chatId, messageId, callbackId, payload.orEmpty(), row, column) }
        }
        if (outcome.action != CALLBACK) throw ApiException(ApiError.Rejected("configuration"))
    }

    companion object {
        /** Anything else (`client`) sent nothing. */
        private const val CALLBACK = "callback"

        /** Pressed only after the user agreed to share the number; a plain press of it sends nothing. */
        private const val REQUEST_CONTACT = "REQUEST_CONTACT"
        private const val AUTHORS = 100

        fun reactions(info: kolibri.sdk.ReactionInfo): ReactionInfoPayload =
            info.rawMsgpackHex?.let { SdkWire.decode(it, ReactionInfoPayload.serializer()) } ?: ReactionInfoPayload(
                counters = info.counters.orEmpty().map { counter ->
                    ReactionCounterPayload(counter.reactionId, counter.count?.toLongOrNull()?.let(::JsonPrimitive))
                },
                yourReaction = info.yourReaction,
                totalCount = info.totalCount?.toLongOrNull()?.let(::JsonPrimitive),
            )
    }
}
