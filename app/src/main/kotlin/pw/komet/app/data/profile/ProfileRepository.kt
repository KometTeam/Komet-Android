package pw.komet.app.data.profile

import pw.komet.app.backend.protocol.ProtocolJson
import kotlinx.serialization.json.JsonObject
import pw.komet.app.data.links.ProfileLink
import pw.komet.app.backend.protocol.textValue
import kotlinx.serialization.json.JsonElement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.core.coroutines.surviving
import pw.komet.app.core.database.AccountEntity
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put
import pw.komet.app.data.contacts.contactName

/**
 * The editable fields are null until the server has been asked: the stored account row
 * keeps only what the settings header shows.
 */
data class UserProfile(
    val fullName: String,
    val phone: String?,
    val avatarUrl: String? = null,
    val firstName: String? = null,
    val lastName: String? = null,
    val description: String? = null,
    val photoId: Long? = null,
    val link: String? = null,
) {
    val isEditable: Boolean get() = firstName != null
}

/** LOGIN (19) carries no profile on a token re-login, so CONTACT_INFO (32) fetches it. */
class ProfileRepository(
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val database: KometDatabase,
    private val source: ProfileSource,
) {
    private val _profile = MutableStateFlow<UserProfile?>(null)
    val profile: StateFlow<UserProfile?> = _profile.asStateFlow()
    private val _deletionAt = MutableStateFlow<Long?>(null)
    private val deletionMutex = Mutex()
    private var deletionRevision = 0L

    /** When the server will delete the profile, once asked to; kept locally as the original keeps it. */
    val deletionAt: StateFlow<Long?> = _deletionAt.asStateFlow()

    suspend fun hydrate() {
        deletionMutex.withLock {
            _deletionAt.value = database.syncState().value(accountId, SyncKeys.PROFILE_DELETION)?.toLongOrNull()?.takeIf { it > 0L }
        }
        val stored = database.accounts().account(accountId) ?: return
        val name = stored.name ?: return
        _profile.value = UserProfile(name, stored.phone, stored.avatarUrl)
    }

    fun load() {
        scope.launch { fetch() }
    }

    private suspend fun fetch(): UserProfile? {
        val contact = try {
            source.own(accountId)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        return store(contact)
    }

    /**
     * NOTIF_PROFILE (159): the account's own profile, changed on another device. The original
     * listens for it only while it waits for its own edit; here it is the profile from then on —
     * a name or picture changed elsewhere used to stay old until the next LOGIN, which a
     * connection kept open in the background puts off for days.
     */
    suspend fun applyPush(payload: JsonObject) {
        val raw = (payload["profile"] as? JsonObject)?.get("contact") ?: payload["contact"] ?: return
        val contact = runCatching { ProtocolJson.decodeFromJsonElement(ContactPayload.serializer(), raw) }.getOrNull() ?: return
        if (contact.resolvedId != 0L && contact.resolvedId != accountId) return
        store(contact)
    }

    /** The own profile as another device may have left it: asked afresh. */
    suspend fun applyContact(contact: ContactPayload) {
        if (contact.resolvedId == accountId) store(contact)
    }

    /** LOGIN's `config.server`, whose `invite-link` is the account's own invite — kept as the original keeps it. */
    suspend fun applyServerConfig(server: Map<String, JsonElement>) {
        if (server.isEmpty()) return
        database.syncState().put(accountId, SyncKeys.PROFILE_INVITE_LINK, server["invite-link"]?.textValue()?.trim().orEmpty())
    }

    /**
     * The original's `ownProfileLink`: the invite from LOGIN, else the profile's public name as
     * an address, asking the server afresh when neither is known yet.
     */
    suspend fun ownLink(): String? {
        ProfileLink.of(database.syncState().value(accountId, SyncKeys.PROFILE_INVITE_LINK))?.let { return it }
        ProfileLink.of(_profile.value?.link)?.let { return it }
        return ProfileLink.of(fetch()?.link)
    }

    /** The answer is the whole new profile, which replaces the stored one. */
    suspend fun update(firstName: String, lastName: String?, description: String): UserProfile =
        apply(source.update(firstName, lastName, description))

    /** [picture] is the prepared JPEG; it is not deleted here. */
    suspend fun setPhoto(picture: java.io.File): UserProfile = apply(source.setPhoto(picture))

    /** By the photo's own id, not the account's. */
    suspend fun removePhoto(photoId: Long): UserProfile = apply(source.removePhoto(accountId, photoId))

    suspend fun refreshDeletion() {
        val revision = deletionMutex.withLock { ++deletionRevision }
        surviving("profile deletion refresh") {
            val at = source.deletionTime()
            deletionMutex.withLock {
                if (revision == deletionRevision) storeDeletion(at)
            }
        }
    }

    /**
     * PROFILE_DELETE (199) `{delete, type: 0}` asks the server to delete the profile later — or,
     * with `delete: false`, not to; its `timestamp` is when, 0 once withdrawn.
     */
    suspend fun setDeletion(delete: Boolean) = deletionMutex.withLock {
        deletionRevision++
        storeDeletion(source.setDeletion(delete))
    }

    private suspend fun storeDeletion(timestamp: Long) {
        val at = timestamp.takeIf { it > 0L }
        database.syncState().put(accountId, SyncKeys.PROFILE_DELETION, (at ?: 0L).toString())
        _deletionAt.value = at
    }

    private suspend fun apply(contact: ContactPayload): UserProfile {
        return store(contact) ?: throw ApiException(ApiError.MalformedResponse)
    }

    private suspend fun store(contact: ContactPayload): UserProfile? {
        val fullName = contactName(contact) ?: return null
        val name = contact.names.firstOrNull { it.type == "ONEME" } ?: contact.names.firstOrNull()
        val phone = contact.resolvedPhone.takeIf { it > 0L }?.let { "+$it" }
            ?: _profile.value?.phone
            ?: database.accounts().account(accountId)?.phone
        val profile = UserProfile(
            fullName = fullName,
            phone = phone,
            avatarUrl = contact.baseUrl?.ifEmpty { null },
            firstName = name?.firstName.orEmpty(),
            lastName = name?.lastName?.ifEmpty { null },
            description = contact.description?.ifEmpty { null },
            photoId = contact.resolvedPhotoId,
            link = contact.link?.ifEmpty { null },
        )
        _profile.value = profile
        database.accounts().upsert(
            AccountEntity(
                id = accountId,
                phone = profile.phone,
                name = profile.fullName,
                avatarUrl = profile.avatarUrl,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        return profile
    }
}
