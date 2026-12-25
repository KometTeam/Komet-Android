package pw.komet.app.data.contacts

import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.core.database.ContactEntity

object ContactEntityMapper {
    fun toEntity(contact: ContactPayload, accountId: Long, saved: Boolean): ContactEntity? {
        val id = contact.resolvedId.takeIf { it != 0L } ?: return null
        val name = contactName(contact) ?: return null
        val phone = contact.resolvedPhone
        return ContactEntity(
            accountId = accountId,
            id = id,
            name = name,
            phone = if (phone > 0L) "+$phone" else "",
            avatarUrl = contact.baseUrl?.takeIf { it.isNotEmpty() },
            verified = "OFFICIAL" in contact.options,
            saved = saved,
            seenRecently = contact.resolvedUpdateTime > 0,
            updateTime = contact.resolvedUpdateTime,
            payload = ProtocolJson.encodeToString(ContactPayload.serializer(), contact),
        )
    }

    fun toRef(entity: ContactEntity): ContactRef =
        ContactRef(name = entity.name, verified = entity.verified, avatarUrl = entity.avatarUrl)

    fun toEntry(entity: ContactEntity): ContactEntry = ContactEntry(
        id = entity.id,
        name = entity.name,
        phone = entity.phone,
        seenRecently = entity.seenRecently,
        isVerified = entity.verified,
        avatarUrl = entity.avatarUrl,
    )

    fun fromRef(
        ref: ContactRef,
        accountId: Long,
        id: Long,
        saved: Boolean,
        phone: String = "",
    ): ContactEntity = ContactEntity(
        accountId = accountId,
        id = id,
        name = ref.name,
        phone = phone,
        avatarUrl = ref.avatarUrl,
        verified = ref.verified,
        saved = saved,
        seenRecently = false,
        updateTime = 0L,
        payload = null,
    )
}
