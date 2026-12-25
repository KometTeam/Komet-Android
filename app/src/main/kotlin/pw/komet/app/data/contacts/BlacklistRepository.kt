package pw.komet.app.data.contacts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.asApiError
import kotlin.coroutines.cancellation.CancellationException

/** One person on the blacklist, as the list screen shows them. */
data class BlockedPerson(val id: Long, val name: String?, val avatarUrl: String?)

/**
 * The original's blacklist: CONTACT_LIST (36) `{status: "BLOCKED"}` walked 100 at a time (20
 * pages at most, as the original stops), CONTACT_UPDATE (34) with BLOCK or UNBLOCK. The server
 * says whether someone is blocked only through that list, so the ids are kept in memory once
 * read, and a block or unblock here updates them at once.
 */
class BlacklistRepository(
    private val contacts: ContactRepository,
    private val source: ContactSource,
) {
    private val _blocked = MutableStateFlow<Set<Long>?>(null)

    /** Null until the list has been read once. */
    val blocked: StateFlow<Set<Long>?> = _blocked.asStateFlow()

    suspend fun load(): Result<List<BlockedPerson>> = try {
        val people = ArrayList<BlockedPerson>()
        source.blocked().forEach { contact ->
            val id = contact.resolvedId.takeIf { it != 0L } ?: return@forEach
            val name = contactName(contact)
            val avatar = contact.baseUrl?.takeIf { it.isNotEmpty() }
            if (name != null) contacts.remember(id, name, verified = false, avatarUrl = avatar)
            if (people.none { it.id == id }) people.add(BlockedPerson(id, name, avatar))
        }
        _blocked.value = people.mapTo(HashSet()) { it.id }
        Result.success(people)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** Null on success, else why not. */
    suspend fun setBlocked(contactId: Long, blocked: Boolean): ApiError? = try {
        source.setBlocked(contactId, blocked)
        _blocked.value = _blocked.value?.let { if (blocked) it + contactId else it - contactId }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.asApiError()
    }
}
