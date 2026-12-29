package pw.komet.app.data.chats

import kolibri.sdk.Ksdk
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.booleanValue
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.textValue
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkLogin
import pw.komet.app.data.links.MaxLink
import kolibri.sdk.ChatReactionSettings as SdkReactionSettings

data class GroupInviteLink(val id: Long, val link: String, val title: String?, val joinCount: Long?)

/**
 * Managing a group or channel on the server. [channel] tells the two apart where the server's
 * requests differ; each write answers with the updated chat when the server sends it. Failures
 * are thrown.
 */
interface ChatAdminSource {
    suspend fun updateInfo(chatId: Long, title: String, description: String): ChatPayload?

    suspend fun addMembers(chatId: Long, userIds: List<Long>): ChatPayload?

    suspend fun removeMember(chatId: Long, userId: Long): ChatPayload?

    suspend fun setAdmin(chatId: Long, channel: Boolean, userId: Long, rights: AdminRights): ChatPayload?

    suspend fun removeAdmin(chatId: Long, channel: Boolean, userId: Long): ChatPayload?

    /** Chat options in the server's keys: member permissions, restrictions, a channel's switches. */
    suspend fun setOptions(chatId: Long, channel: Boolean, options: Map<String, Boolean>): ChatPayload?

    suspend fun transferOwnership(chatId: Long, channel: Boolean, userId: Long): ChatPayload?

    /** Null when the server names none. */
    suspend fun reactionSettings(chatId: Long): ChatReactionSettings?

    /** [forbidden] are the reactions taken away; the answer is the new settings. */
    suspend fun setReactions(chatId: Long, active: Boolean, count: Int, forbidden: List<String>): ChatReactionSettings?

    suspend fun revokeInviteLink(chatId: Long): ChatPayload?

    suspend fun channelLinkSettings(): ChannelLinkRules

    suspend fun setChannelPublicLink(chatId: Long, name: String?): ChatPayload?

    suspend fun publicChannelEligibility(): PublicChannelEligibility

    suspend fun checkChannelName(name: String): ChannelNameCheck

    suspend fun groupInvites(chatId: Long): List<GroupInviteLink>

    suspend fun createGroupInvite(chatId: Long, title: String?): GroupInviteLink

    suspend fun revokeGroupInvite(chatId: Long, inviteId: Long)
}

/**
 * The same through the SDK, which names groups and channels apart: the group's member
 * permissions and its forwarding restriction, a channel's options and revoking a private link
 * are typed there. A channel's name, description, picture and followers go through the group's
 * calls, as the server takes them for both (CHAT_UPDATE 55, CHAT_MEMBERS_UPDATE 77). An option it
 * does not name is refused before anything is sent.
 */
class SdkChatAdmin(private val sdk: SdkCalls) : ChatAdminSource {
    override suspend fun updateInfo(chatId: Long, title: String, description: String): ChatPayload? {
        val input = buildJsonObject {
            put("chat_id", chatId.toString())
            put("title", title)
            put("description", description)
        }.toString()
        return SdkLogin.chatPayload(sdk.run { chatsEditGroupSettings(input) })
    }

    override suspend fun addMembers(chatId: Long, userIds: List<Long>): ChatPayload? {
        val input = buildJsonObject {
            put("chat_id", chatId.toString())
            put("user_ids", JsonArray(userIds.map { JsonPrimitive(it.toString()) }))
            put("show_history", true)
        }.toString()
        return SdkLogin.chatPayload(sdk.run { chatsAddGroupMembers(input) })
    }

    override suspend fun removeMember(chatId: Long, userId: Long): ChatPayload? {
        val input = buildJsonObject {
            put("chat_id", chatId.toString())
            put("user_ids", JsonArray(listOf(JsonPrimitive(userId.toString()))))
        }.toString()
        return SdkLogin.chatPayload(sdk.run { chatsRemoveGroupMembers(input) })
    }

    override suspend fun setAdmin(chatId: Long, channel: Boolean, userId: Long, rights: AdminRights): ChatPayload? =
        SdkLogin.chatPayload(
            if (channel) sdk.run { chatsSetChannelAdmin(chatId, userId, rights.bits) } else sdk.run { chatsSetGroupAdmin(chatId, userId, rights.bits) },
        )

    override suspend fun removeAdmin(chatId: Long, channel: Boolean, userId: Long): ChatPayload? =
        SdkLogin.chatPayload(if (channel) sdk.run { chatsRemoveChannelAdmin(chatId, userId) } else sdk.run { chatsRemoveGroupAdmin(chatId, userId) })

    /** Every key is checked before anything is sent, so an option the SDK lacks changes nothing. */
    override suspend fun setOptions(chatId: Long, channel: Boolean, options: Map<String, Boolean>): ChatPayload? {
        val known = if (channel) CHANNEL_OPTIONS.keys else MEMBER_PERMISSIONS.keys + GROUP_RESTRICTIONS.keys
        if (options.keys.any { it !in known }) {
            throw ApiException(ApiError.Rejected("unsupported_capability"))
        }
        var chat: kolibri.sdk.Chat? = null
        for ((key, value) in options) {
            chat = if (channel) {
                val option = CHANNEL_OPTIONS.getValue(key)
                sdk.run { chatsSetChannelOption(chatId, option, if (value) 1 else 0) }
            } else if (key in GROUP_RESTRICTIONS) {
                val restriction = GROUP_RESTRICTIONS.getValue(key)
                sdk.run { chatsSetGroupRestriction(chatId, restriction, if (value) 1 else 0) }
            } else {
                val (permission, inverted) = MEMBER_PERMISSIONS.getValue(key)
                sdk.run { chatsSetGroupMemberPermission(chatId, permission, if (value != inverted) 1 else 0) }
            }
        }
        return chat?.let(SdkLogin::chatPayload)
    }

    override suspend fun transferOwnership(chatId: Long, channel: Boolean, userId: Long): ChatPayload? = SdkLogin.chatPayload(
        if (channel) sdk.run { chatsTransferChannelOwnership(chatId, userId) } else sdk.run { chatsTransferGroupOwnership(chatId, userId) },
    )

    override suspend fun reactionSettings(chatId: Long): ChatReactionSettings? = settings(sdk.run { chatsReactionSettings(chatId) })

    override suspend fun setReactions(chatId: Long, active: Boolean, count: Int, forbidden: List<String>): ChatReactionSettings? {
        val input = buildJsonObject {
            put("is_active", active)
            put("count", count.coerceIn(1, ChatReactionSettings.MAX_COUNT))
            put("mode", "exclude")
            put("reaction_ids", JsonArray(if (active) forbidden.map(::JsonPrimitive) else emptyList()))
        }.toString()
        return settings(sdk.run { chatsSetReactionSettings(chatId, input) })
    }

    override suspend fun revokeInviteLink(chatId: Long): ChatPayload? = SdkLogin.chatPayload(sdk.run { chatsRevokePrivateLink(chatId) })

    override suspend fun channelLinkSettings(): ChannelLinkRules {
        val settings = sdk.channelLinkSettings()
        return ChannelLinkRules.from(settings.typeEditable, settings.namePrefix, settings.checkDebounceMs)
    }

    override suspend fun setChannelPublicLink(chatId: Long, name: String?): ChatPayload? {
        require(name == null || MaxLink.isPublicName(name))
        val chat = sdk.run { chatsSetChannelPublicLink(chatId, name) }
        return SdkLogin.chatPayload(chat)
    }

    override suspend fun publicChannelEligibility(): PublicChannelEligibility =
        PublicChannelEligibility.fromStatus(sdk.run { chatsCheckPublicChannelEligibility() }.status)

    override suspend fun checkChannelName(name: String): ChannelNameCheck = try {
        if (sdk.run { chatsCheckLink(Ksdk.PUBLIC_LINK_CHANNEL, name) }.accepted) ChannelNameCheck.Available
        else ChannelNameCheck.Invalid()
    } catch (failure: ApiException) {
        ChannelNameCheck.rejected(failure.error)
    }

    override suspend fun groupInvites(chatId: Long): List<GroupInviteLink> =
        sdk.run { chatsGroupInvites(chatId) }.items.map { invite(it) }.distinctBy { it.id }

    override suspend fun createGroupInvite(chatId: Long, title: String?): GroupInviteLink {
        val input = inviteInput(chatId, title)
        return invite(sdk.run { chatsCreateGroupInvite(input) }, created = true)
    }

    override suspend fun revokeGroupInvite(chatId: Long, inviteId: Long) {
        val revoked = sdk.run { chatsRevokeGroupInvite(chatId, inviteId) }
        if (revoked.id.toLongOrNull() != inviteId) throw ApiException(ApiError.MalformedResponse, unknownDelivery = true)
    }

    companion object {
        internal fun inviteInput(chatId: Long, title: String?) = buildJsonObject {
            put("chat_id", chatId.toString())
            title?.trim()?.takeIf { it.isNotEmpty() }?.let { put("title", it) }
        }.toString()

        internal fun invite(item: kolibri.sdk.GroupInvite, created: Boolean = false): GroupInviteLink {
            val id = item.id.toLongOrNull()
            val link = MaxLink.parse(item.link) as? MaxLink.Content
            if (id == null || id == 0L || link?.kind != MaxLink.Kind.Invite || link.url != item.link) {
                throw ApiException(ApiError.MalformedResponse, unknownDelivery = created)
            }
            return GroupInviteLink(id, item.link, item.title?.trim()?.ifEmpty { null }, item.joinCount?.takeIf { it >= 0 })
        }

        /** The group's member permissions: the server's key, the SDK's number, and whether the key says the opposite. */
        private val MEMBER_PERMISSIONS = mapOf(
            "ONLY_OWNER_CAN_CHANGE_ICON_TITLE" to (1 to true),
            "ONLY_ADMIN_CAN_ADD_MEMBER" to (2 to true),
            "ALL_CAN_PIN_MESSAGE" to (3 to false),
            "MEMBERS_CAN_SEE_PRIVATE_LINK" to (4 to false),
            "ONLY_ADMIN_CAN_CALL" to (5 to true),
        )
        private val CHANNEL_OPTIONS = mapOf(
            "COMMENTS" to Ksdk.CHANNEL_COMMENTS,
            "DISABLE_FORWARD" to Ksdk.CHANNEL_DISABLE_FORWARD,
            "JOIN_REQUEST" to Ksdk.CHANNEL_JOIN_REQUEST,
            "CONFIRM_BEFORE_SEND" to Ksdk.CHANNEL_CONFIRM_BEFORE_SEND,
        )
        /** What a group forbids everyone; only its owner sets it. */
        private val GROUP_RESTRICTIONS = mapOf("DISABLE_FORWARD" to Ksdk.GROUP_RESTRICTION_DISABLE_FORWARD)

        fun settings(sdk: SdkReactionSettings): ChatReactionSettings = ChatReactionSettings(
            isActive = sdk.isActive != false,
            count = (sdk.count?.toInt() ?: ChatReactionSettings.MAX_COUNT).coerceIn(1, ChatReactionSettings.MAX_COUNT),
            included = sdk.mode == "include",
            reactionIds = sdk.reactionIds.orEmpty(),
        )
    }
}
