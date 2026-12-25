package pw.komet.app.data.chats

import pw.komet.app.backend.protocol.ChatInfoPayload
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ChatsListResponse
import pw.komet.app.backend.protocol.FoldersResponse
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkLogin
import pw.komet.app.backend.sdk.SdkWire

/** Where the chat list's rows and folders are read from; failures are thrown as `ApiException`. */
interface ChatSource {
    /**
     * Pins [messageId] in the chat (null unpins), notifying the members of a new pin; the answer is
     * the chat as stored when the server sends it.
     */
    suspend fun setPinnedMessage(chatId: Long, messageId: Long?): ChatPayload?

    /** One page after [marker]; the next marker is 0 when the list is done. */
    suspend fun page(marker: Long, count: Int): ChatsListResponse

    suspend fun chat(id: Long): ChatPayload?

    /** The chat as its profile reads it. */
    suspend fun info(id: Long): ChatInfoPayload?

    suspend fun folders(): FoldersResponse
}

/** The same through the SDK, each row read from its raw answer. */
class SdkChatSource(private val sdk: SdkCalls) : ChatSource {
    /** `messagesSetSinglePin`: the same CHAT_UPDATE, checked by the SDK against CHAT_INFO; it names no chat back. */
    override suspend fun setPinnedMessage(chatId: Long, messageId: Long?): ChatPayload? {
        sdk.run { messagesSetSinglePin(chatId, messageId ?: 0L, if (messageId != null) 1 else 0) }
        return null
    }

    override suspend fun page(marker: Long, count: Int): ChatsListResponse {
        val page = sdk.run { chatsList(marker, count) }
        return ChatsListResponse(chats = SdkLogin.chatPayloads(page), marker = page.nextMarker ?: 0L)
    }

    override suspend fun chat(id: Long): ChatPayload? {
        val chat = sdk.run { chatsGet(id) }
        return SdkWire.decode(chat.rawMsgpackHex, ChatPayload.serializer()).takeIf { it.resolvedIdOrNull == id }
    }

    override suspend fun info(id: Long): ChatInfoPayload? =
        SdkWire.decode(sdk.run { chatsGet(id) }.rawMsgpackHex, ChatInfoPayload.serializer())

    override suspend fun folders(): FoldersResponse =
        SdkWire.decode(sdk.run { chatsFolders() }.rawMsgpackHex, FoldersResponse.serializer())
}
