package pw.komet.app.data.chats

import kotlinx.coroutines.flow.update
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.serialization.json.add
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ChatReactionsStatePayload
import kotlin.coroutines.cancellation.CancellationException

/**
 * What the account may do to a group or channel, the original's `ChatAdminState` over the
 * stored chat: the owner may do everything, an admin what his `permissions` bits allow, and a
 * group's members what its `options` leave open to them.
 */
data class ChatAdminRights(
    val isChannel: Boolean,
    val myId: Long,
    val ownerId: Long,
    private val admins: Map<Long, Int>,
    val options: Set<String>,
    val isPublic: Boolean = false,
    /** The chat's address: its public name, or the invite of a private chat. */
    val link: String? = null,
    val isActive: Boolean = false,
) {
    val isOwner: Boolean get() = ownerId == myId
    val isAdmin: Boolean get() = isOwner || myId in admins

    /** The owner first, then the admins, as the original's admin list shows them. */
    val adminIds: List<Long> get() = listOfNotNull(ownerId.takeIf { it != 0L }) + admins.keys.filter { it != ownerId }

    fun isOwner(userId: Long): Boolean = userId == ownerId
    fun isAdmin(userId: Long): Boolean = isOwner(userId) || userId in admins

    fun rightsOf(userId: Long): AdminRights =
        if (isOwner(userId)) AdminRights(AdminRights.OWNER_BITS) else AdminRights(admins[userId] ?: 0)

    private fun can(right: AdminRight) = isOwner || (myId in admins && rightsOf(myId).has(right))

    val canManageChat: Boolean get() = can(AdminRight.EditInfo)
    val canManageAdmins: Boolean get() = can(AdminRight.ManageAdmins)
    val canManageFollowers: Boolean get() = can(AdminRight.ManageFollowers)
    val canEditChannelLink: Boolean get() = isChannel && isActive && isOwner
    val canManageGroupInvites: Boolean
        get() = !isChannel && (can(AdminRight.ManageMembers) || can(AdminRight.EditLink))

    val canEditInfo: Boolean
        get() = canManageChat || (!isChannel && MemberPermission.EditInfo.allowedIn(options))

    val canAddMembers: Boolean
        get() = if (isChannel) can(AdminRight.ManageFollowers) else MemberPermission.AddMembers.allowedIn(options) || can(AdminRight.ManageMembers)

    val canRemoveMembers: Boolean
        get() = can(if (isChannel) AdminRight.ManageFollowers else AdminRight.ManageMembers)

    val hasSettings: Boolean get() = isAdmin || canEditInfo

    fun canEditAdmin(userId: Long): Boolean = canManageAdmins && userId != myId && !isOwner(userId)

    /** An admin may hand on only the rights he holds himself. */
    fun canGrant(right: AdminRight): Boolean = isOwner || rightsOf(myId).has(right)
}

/**
 * The original's `ChatAdminModule` for what is ported: name, description, options and the owner
 * are CHAT_UPDATE (55), members and admins are CHAT_MEMBERS_UPDATE (77). Every answer carries the
 * updated chat, which is stored at once so the list and an open chat follow.
 */
class ChatAdminRepository(
    private val accountId: Long,
    private val chats: ChatRepository,
    private val source: ChatAdminSource,
) {
    fun rightsOf(chatId: Long): ChatAdminRights? = rightsOf(chats.payloadOf(chatId))

    /** Follows the stored chat, so every answer's `chat` reaches the screens at once. */
    fun rightsFlow(chatId: Long): Flow<ChatAdminRights?> = chats.payloadFlow(chatId).map(::rightsOf).distinctUntilChanged()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal fun commentRightsFlow(chatId: Long): Flow<ChatAdminRights?> = rightsFlow(chatId).mapLatest { stored ->
        if (stored != null && stored.ownerId > 0L) stored
        else rightsOf(chats.activeChannel(chatId)) ?: stored
    }

    private fun rightsOf(chat: ChatPayload?): ChatAdminRights? {
        chat ?: return null
        val type = chat.type ?: return null
        if (type == "DIALOG") return null
        return ChatAdminRights(
            isChannel = type == "CHANNEL",
            myId = accountId,
            ownerId = chat.resolvedOwner,
            admins = chat.adminIds().associateWith { chat.adminPermissions(it) },
            options = chat.enabledOptions(),
            isPublic = chat.access == "PUBLIC",
            link = chat.link?.trim()?.ifEmpty { null },
            isActive = chat.status == "ACTIVE",
        )
    }

    suspend fun updateInfo(chatId: Long, title: String, description: String): Boolean =
        apply("updateInfo") { source.updateInfo(chatId, title, description) }

    suspend fun addMembers(chatId: Long, userIds: List<Long>): Boolean =
        userIds.isNotEmpty() && apply("addMembers") { source.addMembers(chatId, userIds) }

    suspend fun removeMember(chatId: Long, userId: Long): Boolean =
        apply("removeMember") { source.removeMember(chatId, userId) }

    /** Appoints or re-rights: CHAT_MEMBERS_UPDATE (77) `{type: "ADMIN", operation: "add", permissions}`. */
    suspend fun setAdmin(chatId: Long, userId: Long, rights: AdminRights): Boolean =
        apply("setAdmin") { source.setAdmin(chatId, isChannel(chatId), userId, rights) }

    suspend fun removeAdmin(chatId: Long, userId: Long): Boolean =
        apply("removeAdmin") { source.removeAdmin(chatId, isChannel(chatId), userId) }

    /** Member permissions and restrictions are chat options (CHAT_UPDATE 55 `{options}`). */
    suspend fun setOptions(chatId: Long, options: Map<String, Boolean>): Boolean =
        apply("setOptions") { source.setOptions(chatId, isChannel(chatId), options) }

    suspend fun transferOwnership(chatId: Long, userId: Long): Boolean =
        apply("transferOwnership") { source.transferOwnership(chatId, isChannel(chatId), userId) }

    private fun isChannel(chatId: Long) = chats.payloadOf(chatId)?.type == "CHANNEL"

    private val reactionCache = MutableStateFlow<Map<Long, ChatReactionSettings>>(emptyMap())

    /** What is known of a chat's reactions, kept for the session, so a change made in the settings reaches an open chat. */
    fun reactionSettingsFlow(chatId: Long): Flow<ChatReactionSettings?> =
        reactionCache.map { it[chatId] }.distinctUntilChanged()

    private val reactionVersions = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    private fun remember(chatId: Long, settings: ChatReactionSettings?): ChatReactionSettings? {
        if (settings != null) reactionCache.update { it + (chatId to settings) }
        return settings
    }

    /**
     * Brings a chat's reaction rules in line with what the chat row says: off needs no request,
     * a chat whose settings never changed (`updateTime` 0) has the defaults, and only a changed
     * one is asked for — once per `updateTime`, so a row stored again asks nothing new.
     */
    suspend fun syncReactions(chatId: Long, state: ChatReactionsStatePayload?) {
        when {
            state == null -> if (chatId !in reactionCache.value) reactionSettings(chatId)
            !state.isActive -> remember(chatId, ChatReactionSettings.OFF)
            state.resolvedUpdateTime == 0L -> remember(chatId, ChatReactionSettings.DEFAULT)
            reactionVersions[chatId] != state.resolvedUpdateTime ->
                if (reactionSettings(chatId) != null) reactionVersions[chatId] = state.resolvedUpdateTime
        }
    }

    /** REACTIONS_SETTINGS_GET_BY_CHAT_ID (258) `{chatIds}`; null when the server names none. */
    suspend fun reactionSettings(chatId: Long): ChatReactionSettings? = remember(chatId, fetchReactionSettings(chatId))

    private suspend fun fetchReactionSettings(chatId: Long): ChatReactionSettings? = try {
        source.reactionSettings(chatId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "reactionSettings failed", e)
        null
    }

    /**
     * CHAT_REACTIONS_SETTINGS_SET (257): `{value: false}` turns reactions off, else
     * `{value: true, count, reactionIds: forbidden, included: false}` — the original always
     * names what is forbidden. The answer is the new settings.
     */
    suspend fun setReactions(chatId: Long, active: Boolean, count: Int, forbidden: List<String>): ChatReactionSettings? =
        remember(chatId, sendReactions(chatId, active, count, forbidden))

    private suspend fun sendReactions(chatId: Long, active: Boolean, count: Int, forbidden: List<String>): ChatReactionSettings? = try {
        source.setReactions(chatId, active, count, forbidden)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "setReactions failed", e)
        null
    }

    /** A new invite, the old one dead (CHAT_UPDATE 55 `{revokePrivateLink: true}`). */
    suspend fun revokeInviteLink(chatId: Long): Boolean =
        apply("revokeInviteLink") { source.revokeInviteLink(chatId) }

    private val linkRules = MutableStateFlow<ChannelLinkRules?>(null)
    val channelLinkRules = linkRules.asStateFlow()

    internal suspend fun refreshChannelLinkSettings() {
        linkRules.value = try {
            source.channelLinkSettings()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun editableChannel(chatId: Long, rules: ChannelLinkRules): ChatAdminRights {
        return checkNotNull(rightsOf(chatId)?.takeIf(rules::editableBy))
    }

    suspend fun publicChannelEligibility(chatId: Long): PublicChannelEligibility {
        editableChannel(chatId, checkNotNull(linkRules.value))
        return source.publicChannelEligibility()
    }

    suspend fun checkChannelName(chatId: Long, name: String): ChannelNameCheck {
        val rules = checkNotNull(linkRules.value)
        val rights = editableChannel(chatId, rules)
        val current = if (rights.isPublic) ChannelNameCheck.currentName(rights.link) else ""
        val fullName = name.trim()
        val initial = ChannelNameCheck.initial(fullName, current, rules.namePrefix)
        return if (initial == ChannelNameCheck.Checking) source.checkChannelName(fullName) else initial
    }

    internal suspend fun setChannelPublicLink(chatId: Long, name: String?): ChannelLinkChange {
        val rules = checkNotNull(linkRules.value)
        val rights = editableChannel(chatId, rules)
        val fullName = name?.trim()
        if (fullName == null) {
            check(rights.isPublic)
        } else {
            val current = if (rights.isPublic) ChannelNameCheck.currentName(rights.link) else ""
            require(ChannelNameCheck.initial(fullName, current, rules.namePrefix) == ChannelNameCheck.Checking)
        }
        return ChannelLinkChange.apply(
            chatId, fullName, rights.link,
            write = { source.setChannelPublicLink(chatId, fullName) },
            reload = { chats.activeChannel(chatId) },
            store = chats::storeCreated,
        )
    }

    suspend fun groupInvites(chatId: Long): List<GroupInviteLink> {
        check(rightsOf(chatId)?.canManageGroupInvites == true)
        return source.groupInvites(chatId)
    }

    suspend fun createGroupInvite(chatId: Long, title: String?): GroupInviteLink {
        check(rightsOf(chatId)?.canManageGroupInvites == true)
        return source.createGroupInvite(chatId, title)
    }

    suspend fun revokeGroupInvite(chatId: Long, inviteId: Long) {
        check(rightsOf(chatId)?.canManageGroupInvites == true)
        source.revokeGroupInvite(chatId, inviteId)
    }

    private suspend fun apply(what: String, request: suspend () -> ChatPayload?): Boolean = try {
        request()?.let { chats.storeCreated(it) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "$what failed", e)
        false
    }

    private companion object {
        const val TAG = "ChatAdmin"
    }
}
