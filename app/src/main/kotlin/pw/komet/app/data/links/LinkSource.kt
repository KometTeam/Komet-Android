package pw.komet.app.data.links

import kolibri.sdk.JoinReceipt
import kolibri.sdk.ResolvedLink as SdkResolvedLink
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.LinkInfoResponse
import pw.komet.app.backend.protocol.LinkUserPayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire

/** What a link points at, and joining by it; failures are thrown as `ApiException`. */
interface LinkSource {
    suspend fun info(url: String): LinkInfoResponse

    suspend fun inspectGroupInvite(url: String): ChatPayload

    suspend fun join(url: String, groupInvite: Boolean): LinkJoin
}

class SdkLinkSource(private val sdk: SdkCalls) : LinkSource {
    override suspend fun info(url: String): LinkInfoResponse = of(sdk.run { resolveLink(url) })

    override suspend fun inspectGroupInvite(url: String): ChatPayload {
        val group = sdk.run { chatsInspectGroupInvite(url) }
        return SdkWire.decode(group.rawMsgpackHex, ChatPayload.serializer())
    }

    override suspend fun join(url: String, groupInvite: Boolean): LinkJoin =
        joinResult(sdk.run { if (groupInvite) chatsJoinGroupInvite(url) else chatsJoinLink(url) })

    companion object {
        internal fun joinResult(receipt: JoinReceipt): LinkJoin = when (receipt.status) {
            "joined" -> LinkJoin.Joined(SdkWire.decode(receipt.chat.rawMsgpackHex, ChatPayload.serializer()))
            "request_submitted" -> LinkJoin.RequestSubmitted
            else -> throw ApiException(ApiError.MalformedResponse)
        }

        fun of(link: SdkResolvedLink): LinkInfoResponse = LinkInfoResponse(
            chat = link.chat?.let { SdkWire.decode(it.rawMsgpackHex, ChatPayload.serializer()) },
            user = link.user?.let { LinkUserPayload(contact = SdkWire.decode(it.rawMsgpackHex, ContactPayload.serializer())) },
            message = link.message?.let { SdkWire.decode(it.rawMsgpackHex, ContentMessagePayload.serializer()) },
        )
    }
}
