package pw.komet.app.backend.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class SearchResponse(
    val result: List<SearchResultPayload> = emptyList(),
)

@Serializable
data class SearchResultPayload(
    val chat: SearchChatPayload? = null,
    val message: SearchMessagePayload? = null,
)

@Serializable
data class SearchChatPayload(
    val id: JsonElement? = null,
    val type: String? = null,
    val title: String? = null,
    val baseIconUrl: String? = null,
    val link: String? = null,
    val lastMessage: SearchMessagePayload? = null,
) {
    val resolvedId: Long get() = id.longValue() ?: 0L
}

@Serializable
data class SearchMessagePayload(
    val text: String? = null,
)
