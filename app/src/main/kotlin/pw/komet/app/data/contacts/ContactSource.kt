package pw.komet.app.data.contacts

import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.ContactPresencePayload

/** Where people and what is done to them come from; failures are thrown as `ApiException`. */
interface ContactSource {
    suspend fun byIds(ids: List<Long>): List<ContactPayload>

    suspend fun photos(userId: Long, offset: Int): ContactPhotoPage

    suspend fun addressBook(): List<ContactPayload>

    /** The server's card of the added contact, when it sends one. */
    suspend fun add(id: Long, firstName: String?): ContactPayload?

    /** Null when nobody was found under [phone]. */
    suspend fun addByPhone(phone: String, firstName: String, lastName: String): ContactPayload?

    suspend fun rename(id: Long, firstName: String, lastName: String): ContactPayload?

    suspend fun remove(id: Long)

    suspend fun blocked(): List<ContactPayload>

    suspend fun setBlocked(id: Long, blocked: Boolean)

    /** Who is online, by id; whoever the server does not report is missing. */
    suspend fun presence(ids: List<Long>): Map<Long, ContactPresencePayload>
}

