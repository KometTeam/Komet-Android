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
    val chatId: JsonElement? = null,
    val message: SearchMessagePayload? = null,
) {
    val resolvedChatId: Long get() = chatId.longValue() ?: 0L
}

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
    val id: JsonElement? = null,
    val text: String? = null,
    val time: JsonElement? = null,
    val sender: JsonElement? = null,
) {
    val resolvedId: String? get() = id.textValue()
    val resolvedTime: Long get() = time.longValue() ?: 0L
    val resolvedSender: Long get() = sender.longValue() ?: 0L
}
