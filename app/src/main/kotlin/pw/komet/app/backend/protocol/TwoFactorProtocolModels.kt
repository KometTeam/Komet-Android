package pw.komet.app.backend.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class TwoFactorDetailsResponse(
    val password: TwoFactorPasswordPayload? = null,
)

@Serializable
data class TwoFactorPasswordPayload(
    val enabled: JsonElement? = null,
    val email: String? = null,
    val hint: String? = null,
)

