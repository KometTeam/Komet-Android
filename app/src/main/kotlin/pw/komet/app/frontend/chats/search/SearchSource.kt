package pw.komet.app.frontend.chats.search

import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.SearchResponse
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire

/** The first page of each search the search screen runs; failures are thrown as `ApiException`. */
interface SearchSource {
    suspend fun messages(query: String): SearchResponse

    suspend fun public(query: String): SearchResponse

    suspend fun phone(phone: String): ContactPayload?
}

/** The same page sizes as Komet asks (the SDK's public search gives 20). */
class SdkSearchSource(private val sdk: SdkCalls) : SearchSource {
    override suspend fun messages(query: String): SearchResponse =
        SdkWire.decode(sdk.run { messagesSearchAllPage(MESSAGES, query) }.rawMsgpackHex, SearchResponse.serializer())

    override suspend fun public(query: String): SearchResponse =
        SdkWire.decode(sdk.run { clientGlobalSearch(query) }.rawMsgpackHex, SearchResponse.serializer())

    override suspend fun phone(phone: String): ContactPayload? =
        sdk.run { usersFindByPhone(phone) }?.let { SdkWire.decode(it.rawMsgpackHex, ContactPayload.serializer()) }

    private companion object {
        const val MESSAGES = 50
    }
}
