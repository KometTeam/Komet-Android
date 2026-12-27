package pw.komet.app.data.contacts

import kolibri.sdk.User
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.ContactPresencePayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire

/** [ContactSource] over the SDK's typed operations. */
class SdkContactSource(private val sdk: SdkCalls) : ContactSource {
    override suspend fun byIds(ids: List<Long>): List<ContactPayload> =
        ids.distinct().chunked(BATCH).flatMap { chunk ->
            sdk.run { usersGetMany(chunk.toLongArray()) }.items.map { it.toPayload() }
        }

    /** The book the SDK keeps from sign-in and its contact events; the server is not asked here. */
    override suspend fun addressBook(): List<ContactPayload> =
        sdk.run { usersContacts() }.items.map { it.card.toPayload() }

    override suspend fun add(id: Long, firstName: String?): ContactPayload? {
        val input = buildJsonObject {
            put("user_id", id.toString())
            if (firstName != null) put("first_name", firstName)
        }.toString()
        return sdk.run { usersAddContact(input) }.toPayload()
    }

    override suspend fun addByPhone(phone: String, firstName: String, lastName: String): ContactPayload? {
        val input = buildJsonObject {
            put("phone", phone)
            put("first_name", firstName)
            if (lastName.isNotEmpty()) put("last_name", lastName)
        }.toString()
        return sdk.run { usersAddContactByPhone(input) }?.toPayload()
    }

    override suspend fun rename(id: Long, firstName: String, lastName: String): ContactPayload? {
        val input = buildJsonObject {
            put("user_id", id.toString())
            put("first_name", firstName)
            if (lastName.isEmpty()) put("clear_last_name", true) else put("last_name", lastName)
        }.toString()
        return sdk.run { usersRenameContact(input) }.toPayload()
    }

    override suspend fun remove(id: Long) {
        sdk.run { usersRemoveContact(id) }
    }

    override suspend fun blocked(): List<ContactPayload> {
        val people = ArrayList<ContactPayload>()
        var page = sdk.run { usersBlocked() }
        for (index in 0 until MAX_PAGES) {
            people.addAll(page.items.map { it.toPayload() })
            val cursor = page.nextCursor ?: break
            page = sdk.run { usersBlockedNext(cursor) }
        }
        return people
    }

    override suspend fun setBlocked(id: Long, blocked: Boolean) {
        sdk.run { if (blocked) usersBlock(id) else usersUnblock(id) }
    }

    override suspend fun presence(ids: List<Long>): Map<Long, ContactPresencePayload> =
        sdk.run { usersPresence(ids.distinct().toLongArray()) }.items.mapNotNull { row ->
            val id = row.userId.toLongOrNull() ?: return@mapNotNull null
            id to ContactPresencePayload(
                status = Presence.presenceCode(row.status, row.statusCode)?.let(::JsonPrimitive),
                seen = row.lastSeenUnixSeconds?.toLongOrNull()?.let(::JsonPrimitive),
            )
        }.toMap()

    internal object Presence {
        /** The server's own number for the status the SDK names; it hands the number over only for an unknown one. */
        fun presenceCode(status: String, code: Long?): Long? = when (status) {
            "offline" -> 0L
            "online" -> 1L
            "was_recently" -> 2L
            "was_long_ago" -> 3L
            else -> code
        }
    }

    private fun User.toPayload(): ContactPayload = SdkWire.decode(rawMsgpackHex, ContactPayload.serializer())

    private companion object {
        const val BATCH = 100
        const val MAX_PAGES = 50
    }
}
