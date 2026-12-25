package pw.komet.app.backend.protocol

import kotlinx.serialization.Serializable

@Serializable
data class ComplainReasonsResponse(
    val complains: List<ComplainReasonGroup> = emptyList(),
)

@Serializable
data class ComplainReasonGroup(
    val typeId: Int = 0,
    val reasons: List<ComplainReasonPayload> = emptyList(),
)

@Serializable
data class ComplainReasonPayload(
    val reasonId: Int = 0,
    val reasonTitle: String? = null,
)

