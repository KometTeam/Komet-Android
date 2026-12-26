package pw.komet.app.data.crypto

import kolibri.sdk.Ksdk
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.data.chats.ChatEntityMapper
import pw.komet.app.data.chats.ChatRepository
import pw.komet.app.data.chats.MessageActionRepository

/**
 * An offer or an answer is sent at once, past the outbox: the session needs the message's id, and
 * a handshake that waited in a queue would meet a peer who has moved on. It is stored as a sent
 * message is.
 */
class SdkE2eeTransport(
    private val sdk: SdkCalls,
    private val accountId: Long,
    database: KometDatabase,
    private val chats: ChatRepository,
    private val actions: MessageActionRepository,
) : E2eeTransport {
    private val messages = database.messages()

    override suspend fun send(chatId: Long, text: String): String? {
        val receipt = sdk.run { messagesSendTextWithoutPreview(Ksdk.SEND_TARGET_CHAT, chatId, System.currentTimeMillis(), text) }
        val sent = SdkWire.decode(receipt.message.rawMsgpackHex, ContentMessagePayload.serializer())
        ChatEntityMapper.toMessageEntity(sent, accountId, chatId)?.let { messages.upsert(listOf(it)) }
        chats.applyIncomingMessage(chatId, sent, incrementUnread = false)
        return sent.resolvedId?.takeIf { it.isNotEmpty() }
    }

    override suspend fun edit(chatId: Long, messageId: String, text: String) {
        actions.edit(chatId, messageId, text)
    }
}
