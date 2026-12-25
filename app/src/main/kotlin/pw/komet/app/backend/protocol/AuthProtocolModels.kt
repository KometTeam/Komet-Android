package pw.komet.app.backend.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

@Serializable
data class AccountIdentity(
    val id: JsonElement? = null,
    val contactId: JsonElement? = null,
    val accountId: JsonElement? = null,
)

/** Avatars the server offers a new account, delivered inside the AUTH answer itself. */
@Serializable
data class PresetAvatarCategoryPayload(
    val name: String? = null,
    val avatars: List<PresetAvatarPayload> = emptyList(),
)

@Serializable
data class PresetAvatarPayload(
    val id: JsonElement? = null,
    val url: String? = null,
) {
    val resolvedId: Long? get() = id.longValue()
}

@Serializable
data class LoginResponse(
    @Serializable(with = ChatRows::class)
    val chats: List<ChatPayload> = emptyList(),
    val config: LoginConfigPayload = LoginConfigPayload(),
    val presence: Map<String, ContactPresencePayload> = emptyMap(),
    val chatMarker: Long = 0L,
    /** The account's own profile, with its number — CONTACT_INFO about oneself may leave the number out. */
    val profile: LoginProfilePayload? = null,
)

@Serializable
data class LoginProfilePayload(val contact: ContactPayload? = null)

private fun AccountIdentity.resolvedId(): Long? =
    id.asLong() ?: contactId.asLong() ?: accountId.asLong()

private fun JsonElement?.asLong(): Long? = when (this) {
    is JsonPrimitive -> longOrNull ?: content.toLongOrNull()
    else -> null
}
