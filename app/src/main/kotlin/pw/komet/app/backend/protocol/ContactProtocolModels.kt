package pw.komet.app.backend.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class PresenceResponse(
    val presence: Map<String, ContactPresencePayload> = emptyMap(),
)

@Serializable
data class ContactPresencePayload(
    val status: JsonElement? = null,
    val seen: JsonElement? = null,
) {
    val resolvedStatus: Int get() = status.intValue() ?: 0
    val resolvedSeen: Long get() = seen.longValue() ?: 0L
}

@Serializable
data class ContactPayload(
    val id: JsonElement? = null,
    val phone: JsonElement? = null,
    val names: List<ContactNamePayload> = emptyList(),
    val options: List<String> = emptyList(),
    val baseUrl: String? = null,
    /** The picture at its own size; [baseUrl] is a small square of it. */
    val baseRawUrl: String? = null,
    val photoId: JsonElement? = null,
    val updateTime: JsonElement? = null,
    val description: String? = null,
    val about: String? = null,
    val link: String? = null,
    val accountStatus: JsonElement? = null,
    /** When the account was created; MAX's own client reads it as milliseconds. */
    val registrationTime: JsonElement? = null,
    /** The country of the account's number, as an ISO code. */
    val country: String? = null,
) {
    val resolvedId: Long get() = id.longValue() ?: 0L
    val resolvedPhone: Long get() = phone.longValue() ?: 0L
    val resolvedUpdateTime: Long get() = updateTime.longValue() ?: 0L
    val resolvedPhotoId: Long? get() = photoId.longValue()
    val resolvedAccountStatus: Int get() = accountStatus.intValue() ?: 0
}

@Serializable
data class ContactNamePayload(
    val type: String? = null,
    val firstName: String? = null,
    val lastName: String? = null,
    val name: String? = null,
) {
    fun fullName(): String? {
        val full = "${firstName.orEmpty()} ${lastName.orEmpty()}".trim()
        return full.ifEmpty { name.orEmpty() }.ifEmpty { null }
    }
}
