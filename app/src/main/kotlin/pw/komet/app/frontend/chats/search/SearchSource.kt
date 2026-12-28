package pw.komet.app.frontend.chats.search

import kolibri.sdk.MessageSearchPage
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.SearchResponse
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire

interface SearchSource {
    suspend fun messages(query: String, cursor: String?): GlobalMessagePage

    suspend fun public(query: String): SearchResponse

    suspend fun phone(phone: String): ContactPayload?
}

class SdkSearchSource(private val sdk: SdkCalls) : SearchSource {
    override suspend fun messages(query: String, cursor: String?): GlobalMessagePage {
        val page = sdk.run {
            if (cursor == null) messagesSearchAll(query) else messagesSearchAllNext(cursor, query)
        }
        return parseMessageSearch(page)
    }

    override suspend fun public(query: String): SearchResponse =
        SdkWire.decode(sdk.run { clientGlobalSearch(query) }.rawMsgpackHex, SearchResponse.serializer())

    override suspend fun phone(phone: String): ContactPayload? =
        sdk.run { usersFindByPhone(phone) }?.let { SdkWire.decode(it.rawMsgpackHex, ContactPayload.serializer()) }
}

internal fun parseMessageSearch(page: MessageSearchPage): GlobalMessagePage {
    val hits = page.items.mapNotNull { item ->
        val chatId = item.chatId.toLongOrNull() ?: return@mapNotNull null
        val message = item.message
        val id = message.id.value.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        MessageSearchHit(
            chatId = chatId,
            messageId = id,
            text = message.text?.takeIf { it.isNotBlank() },
            time = message.time?.toLongOrNull()?.takeIf { it > 0 } ?: id.toLongOrNull()?.shr(16) ?: 0L,
            highlights = item.highlights.orEmpty().filter { it.isNotBlank() },
        )
    }
    return GlobalMessagePage(hits, page.nextCursor)
}
