package pw.komet.app.backend.protocol

import kotlinx.serialization.Serializable

@Serializable
data class LinkInfoResponse(
    val chat: ChatPayload? = null,
    val user: LinkUserPayload? = null,
    /** The post a post link points at, when the server found it. */
    val message: ContentMessagePayload? = null,
)

@Serializable
data class LinkUserPayload(
    val contact: ContactPayload? = null,
)
