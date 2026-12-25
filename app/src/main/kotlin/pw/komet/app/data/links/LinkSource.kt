package pw.komet.app.data.links

import kolibri.sdk.ResolvedLink as SdkResolvedLink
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

    /** The chat joined, when the answer names it. */
    suspend fun join(url: String): ChatPayload?
}

/** The SDK reads any link with one call (a group invite as a chat) and joins with one call. */
class SdkLinkSource(private val sdk: SdkCalls) : LinkSource {
    override suspend fun info(url: String): LinkInfoResponse = of(sdk.run { resolveLink(url) })

    override suspend fun join(url: String): ChatPayload? =
        SdkWire.decode(sdk.run { chatsJoinLink(url) }.chat.rawMsgpackHex, ChatPayload.serializer())

    companion object {
        fun of(link: SdkResolvedLink): LinkInfoResponse = LinkInfoResponse(
            chat = link.chat?.let { SdkWire.decode(it.rawMsgpackHex, ChatPayload.serializer()) },
            user = link.user?.let { LinkUserPayload(contact = SdkWire.decode(it.rawMsgpackHex, ContactPayload.serializer())) },
            message = link.message?.let { SdkWire.decode(it.rawMsgpackHex, ContentMessagePayload.serializer()) },
        )
    }
}
