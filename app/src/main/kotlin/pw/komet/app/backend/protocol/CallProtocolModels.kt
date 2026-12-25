package pw.komet.app.backend.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

@Serializable
data class CallMessagePayload(
    val id: JsonElement? = null,
    val sender: JsonElement? = null,
    val time: JsonElement? = null,
    val attaches: List<CallAttachmentPayload> = emptyList(),
) {
    val resolvedId: String? get() = id.textValue()
    val resolvedSender: Long get() = sender.longValue() ?: 0L
    val resolvedTime: Long get() = time.longValue() ?: 0L
}

@Serializable
data class CallAttachmentPayload(
    @SerialName("_type") val type: String? = null,
    val contactIds: List<Long> = emptyList(),
    val hangupType: String? = null,
    val duration: Int = 0,
    val joinLink: JsonElement? = null,
) {
    val hasJoinLink: Boolean get() = joinLink != null && joinLink !is JsonNull
}
