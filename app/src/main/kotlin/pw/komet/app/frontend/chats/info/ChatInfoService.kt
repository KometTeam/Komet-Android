package pw.komet.app.frontend.chats.info

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import pw.komet.app.backend.Api
import pw.komet.app.backend.protocol.ChatInfoPayload
import pw.komet.app.backend.protocol.ContactNamePayload
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.PresenceResponse
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.chats.ChatMeta

data class ContactProfileInfo(
    val id: Long,
    val name: String?,
    val realName: String?,
    val avatarUrl: String?,
    val phone: String?,
    val bio: String?,
    val link: String?,
    val verified: Boolean,
    val bot: Boolean,
    val deleted: Boolean,
    val saved: Boolean,
    val presenceStatus: Int = 0,
    val seenTime: Long = 0L,
    /** The two halves of [name] as the server keeps them, for editing: a space inside a first name is not a split. */
    val firstName: String? = null,
    val lastName: String? = null,
    /** The picture at its own size, for the profile's pulled-down photo. */
    val rawAvatarUrl: String? = null,
    val photoId: Long? = null,
)

data class ChatMemberInfo(
    val profile: ContactProfileInfo,
    val owner: Boolean,
    val admin: Boolean,
)

data class ContactPresenceInfo(
    val status: Int,
    val seen: Long,
)

data class ChatInfoDetails(
    val id: Long,
    val type: String,
    val title: String?,
    val avatarUrl: String?,
    val verified: Boolean,
    val description: String?,
    val rawAvatarUrl: String? = null,
    val link: String?,
    val participantsCount: Int,
    val peer: ContactProfileInfo?,
    val members: List<ChatMemberInfo>,
    val anchorMessageId: String?,
    /** MAX's "Registered channel" (`A_PLUS_CHANNEL`). */
    val registered: Boolean = false,
)

/** CHAT_INFO (48), batched CONTACT_INFO (32) and presence (35), with an offline fallback. */
class ChatInfoService(private val account: AccountSession) {
    private val contacts get() = account.contacts

    suspend fun addContact(profile: ContactProfileInfo): ContactProfileInfo? {
        val answer = quietly { Result.success(contacts.addReturning(profile.id)) } ?: return null
        val returned = answer.getOrNull()?.let {
            parseContactProfiles(listOf(it), knownSavedIds())[profile.id]
        }
        val saved = (returned ?: profile).copy(saved = true)
        contacts.rememberSaved(
            id = saved.id,
            name = saved.name.orEmpty(),
            phone = saved.phone.orEmpty(),
            verified = saved.verified,
            avatarUrl = saved.avatarUrl,
        )
        return saved
    }

    suspend fun load(chatId: Long): ChatInfoDetails = coroutineScope {
        val fallback = account.chats.meta(chatId)
        val chat = if (Api.authorized.value) requestChat(chatId) else null
        if (chat != null && chat.type?.ifEmpty { null } != "DIALOG") {
            account.chats.rememberSearchChat(
                id = chat.resolvedId,
                type = chat.type.orEmpty().ifEmpty { "DIALOG" },
                title = chat.title.orEmpty(),
                avatarUrl = chat.baseIconUrl,
            )
        }

        val type = chat?.type?.ifEmpty { null } ?: fallback?.type ?: "DIALOG"
        val participantIds = chat?.participantIds().orEmpty()
            .ifEmpty { fallback?.participants?.keys?.toList().orEmpty() }
        val peerId = if (type == "DIALOG") {
            fallback?.otherId ?: participantIds.firstOrNull { it != account.accountId }
        } else {
            null
        }
        val requestedIds = when (type) {
            "DIALOG" -> listOfNotNull(peerId)
            "CHAT" -> participantIds.take(MAX_MEMBERS)
            else -> emptyList()
        }
        val contactsRequest = async { requestContacts(requestedIds) }
        val presenceRequest = async { requestPresence(requestedIds) }
        val contactData = contactsRequest.await()
        val presenceData = presenceRequest.await()
        val ownerId = chat?.resolvedOwner ?: 0L
        val adminIds = chat?.adminParticipantIds().orEmpty().toSet()
        presenceData.forEach { (id, state) -> contacts.rememberPresence(id, state.status, state.seen) }
        val profiles = requestedIds.associateWith { id ->
            val parsed = contactData[id] ?: fallbackProfile(id, fallback, peerId)
            val state = presenceData[id]
            parsed.copy(
                presenceStatus = state?.status ?: 0,
                seenTime = state?.seen ?: 0L,
            )
        }
        val peer = peerId?.let(profiles::get)
        peer?.let { profile ->
            contacts.remember(profile.id, profile.name.orEmpty(), profile.verified, profile.avatarUrl)
            if (account.chats.payloadOf(chatId) == null) account.chats.rememberDialog(profile.id, profile.name.orEmpty(), profile.avatarUrl)
        }
        val title = when {
            type == "DIALOG" && peer != null -> peer.name
            chat != null -> chat.title?.takeIf { it.isNotEmpty() } ?: fallback?.title
            else -> fallback?.title
        }
        val avatar = if (type == "DIALOG") {
            peer?.avatarUrl ?: fallback?.avatarUrl
        } else {
            chat?.baseIconUrl?.ifEmpty { null } ?: fallback?.avatarUrl
        }
        val count = chat?.participantsCount
            ?: fallback?.participantsCount
            ?: participantIds.size

        ChatInfoDetails(
            id = chatId,
            type = type,
            title = title,
            avatarUrl = avatar,
            rawAvatarUrl = peer?.rawAvatarUrl.takeIf { type == "DIALOG" },
            verified = peer?.verified ?: fallback?.verified ?: false,
            description = chat?.description?.ifEmpty { null },
            link = chat?.link?.ifEmpty { null },
            participantsCount = count,
            peer = peer,
            members = requestedIds.mapNotNull { id ->
                profiles[id]?.let { profile ->
                    ChatMemberInfo(profile, owner = id == ownerId, admin = id in adminIds)
                }
            },
            anchorMessageId = chat?.lastMessage?.resolvedId,
            registered = type == "CHANNEL" && account.chats.payloadOf(chatId)?.enabledOptions()?.contains(REGISTERED_CHANNEL) == true,
        )
    }

    private fun fallbackProfile(
        id: Long,
        fallback: ChatMeta?,
        peerId: Long?,
    ): ContactProfileInfo {
        val ref = contacts.get(id)
        val isPeer = id == peerId
        return ContactProfileInfo(
            id = id,
            name = ref?.name ?: fallback?.title?.takeIf { isPeer },
            realName = null,
            avatarUrl = ref?.avatarUrl ?: fallback?.avatarUrl?.takeIf { isPeer },
            phone = null,
            bio = null,
            link = null,
            verified = ref?.verified ?: false,
            bot = false,
            deleted = false,
            saved = id in contacts.savedContactIds,
        )
    }

    private suspend fun requestChat(chatId: Long): ChatInfoPayload? {
        return quietly { account.chats.chatInfo(chatId) }
    }

    private suspend fun requestContacts(ids: List<Long>): Map<Long, ContactProfileInfo> {
        if (ids.isEmpty() || !Api.authorized.value) return emptyMap()
        val found = quietly { contacts.profiles(ids) } ?: return emptyMap()
        return parseContactProfiles(found, knownSavedIds())
    }

    private suspend fun requestPresence(ids: List<Long>): Map<Long, ContactPresenceInfo> {
        if (ids.isEmpty() || !Api.authorized.value) return emptyMap()
        val found = quietly { contacts.presences(ids) } ?: return emptyMap()
        return found.mapValues { (_, presence) -> ContactPresenceInfo(presence.resolvedStatus, presence.resolvedSeen) }
    }

    private fun knownSavedIds(): Set<Long>? = contacts.savedContactIds.takeIf { contacts.loaded.value }

    private suspend inline fun <T> quietly(block: () -> T): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val MAX_MEMBERS = 100
        const val REGISTERED_CHANNEL = "A_PLUS_CHANNEL"
    }
}

internal fun parseContactProfiles(
    contacts: List<ContactPayload>,
    savedIds: Set<Long>? = null,
): Map<Long, ContactProfileInfo> {
    return buildMap {
        for (contact in contacts) {
            val id = contact.resolvedId
            if (id == 0L) continue
            val names = contactNames(contact.names)
            val customName = names["CUSTOM"]
            val onemeName = names["ONEME"]
            val name = customName ?: onemeName ?: names.values.firstOrNull()
            val digits = contact.resolvedPhone.takeIf { it > 0 }?.toString().orEmpty()
            val shown = contact.names.firstOrNull { it.type == "CUSTOM" && !it.fullName().isNullOrBlank() }
                ?: contact.names.firstOrNull { it.type == "ONEME" }
                ?: contact.names.firstOrNull()
            put(
                id,
                ContactProfileInfo(
                    id = id,
                    name = name,
                    realName = onemeName?.takeIf { it != name },
                    avatarUrl = contact.baseUrl?.ifEmpty { null },
                    phone = digits.takeIf { it.isNotEmpty() }?.let { "+$it" },
                    bio = contact.description?.ifEmpty { null }
                        ?: contact.about?.ifEmpty { null },
                    link = contact.link?.ifEmpty { null },
                    verified = "OFFICIAL" in contact.options,
                    bot = "BOT" in contact.options,
                    deleted = contact.resolvedAccountStatus != 0,
                    saved = savedIds?.contains(id) ?: (customName != null),
                    rawAvatarUrl = contact.baseRawUrl?.ifEmpty { null },
                    photoId = contact.resolvedPhotoId?.takeIf { it > 0 },
                    firstName = shown?.firstName?.trim() ?: shown?.name?.trim(),
                    lastName = shown?.lastName?.trim(),
                ),
            )
        }
    }
}

internal fun parsePresence(payload: PresenceResponse): Map<Long, ContactPresenceInfo> {
    return buildMap {
        payload.presence.forEach { (key, presence) ->
            val id = key.toLongOrNull() ?: return@forEach
            put(id, ContactPresenceInfo(presence.resolvedStatus, presence.resolvedSeen))
        }
    }
}

private fun contactNames(source: List<ContactNamePayload>): Map<String, String> {
    return buildMap {
        source.forEachIndexed { index, item ->
            val type = item.type.orEmpty().ifEmpty { "OTHER_$index" }
            item.fullName()?.let { put(type, it) }
        }
    }
}
