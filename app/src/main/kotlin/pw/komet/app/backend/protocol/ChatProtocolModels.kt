package pw.komet.app.backend.protocol

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

@Serializable
data class ChatsListResponse(
    @Serializable(with = ChatRows::class)
    val chats: List<ChatPayload> = emptyList(),
    val marker: Long = 0L,
)

@Serializable
data class FoldersResponse(
    val folders: List<ChatFolderPayload> = emptyList(),
    val foldersOrder: List<JsonElement> = emptyList(),
) {
    fun resolvedOrder(): List<String> = foldersOrder.mapNotNull(JsonElement::textValue)
}

@Serializable
data class ChatPayload(
    val id: JsonElement? = null,
    val type: String? = null,
    val status: String? = null,
    val title: String? = null,
    val baseIconUrl: String? = null,
    val baseUrl: String? = null,
    /** "PUBLIC" or "PRIVATE"; a private chat is joined only through its invite. */
    val access: String? = null,
    /** The chat's address: its public name for a public one, its invite for a private one. */
    val link: String? = null,
    /** Whether reactions are on, and when their settings last changed (0: never — the defaults). */
    val reactions: ChatReactionsStatePayload? = null,
    val participants: Map<String, JsonElement> = emptyMap(),
    val participantsCount: JsonElement? = null,
    val options: Map<String, JsonElement> = emptyMap(),
    val lastMessage: ContentMessagePayload? = null,
    val pinnedMessage: ContentMessagePayload? = null,
    val hidePinnedMessage: Boolean = false,
    val markedAsUnread: Boolean = false,
    val lastEventTime: JsonElement? = null,
    /** When the chat began for this account; clearing the history moves it on (NOTIF_CHAT). */
    val created: JsonElement? = null,
    val newMessages: JsonElement? = null,
    /** The server's pointer to the latest mention of the account in this chat; 0 when there is none. */
    val lastMentionMessageId: JsonElement? = null,
    val owner: JsonElement? = null,
    val admins: List<JsonElement> = emptyList(),
    val adminParticipants: Map<String, JsonElement> = emptyMap(),
    val videoConversation: JsonElement? = null,
    val isSuspended: Boolean = false,
    val restrictions: JsonElement? = null,
) {
    val resolvedIdOrNull: Long? get() = id.longValue()

    /** The original's `_resolvePublicLink`: only a public chat's address names its posts. */
    val publicLink: String? get() = link?.trim()?.takeIf { access == "PUBLIC" && it.isNotEmpty() }
    val resolvedOwner: Long get() = owner.longValue() ?: 0L

    /** The server names admins either as a list or as a participant map. */
    fun adminIds(): Set<Long> = admins.mapNotNullTo(LinkedHashSet()) { it.longValue() }
        .ifEmpty { adminParticipants.keys.mapNotNullTo(LinkedHashSet(), String::toLongOrNull) }
    val resolvedId: Long get() = id.longValue() ?: 0L
    val resolvedParticipantsCount: Int get() = participantsCount.intValue() ?: participantMarks().size
    val resolvedLastEventTime: Long get() = lastEventTime.longValue() ?: 0L
    val resolvedUnreadCount: Int get() = newMessages.intValue() ?: 0

    fun participantMarks(): Map<Long, Long> = participants.mapNotNull { (id, mark) ->
        id.toLongOrNull()?.let { it to (mark.longValue() ?: 0L) }
    }.toMap()

    /** An admin's rights as the server's bit set; 0 when the entry carries none. */
    fun adminPermissions(userId: Long): Int =
        ((adminParticipants[userId.toString()] as? JsonObject)?.get("permissions")).intValue() ?: 0

    fun enabledOptions(): Set<String> = options.mapNotNullTo(LinkedHashSet()) { (name, value) ->
        name.takeIf { value.booleanValue() }
    }

    fun withLastMessage(message: ContentMessagePayload, incrementUnread: Boolean): ChatPayload = copy(
        lastMessage = message,
        lastEventTime = message.time,
        newMessages = jsonNumber(resolvedUnreadCount + if (incrementUnread) 1 else 0),
    )

    fun withPinnedMessage(message: ContentMessagePayload?): ChatPayload =
        copy(
            pinnedMessage = message,
            hidePinnedMessage = hidePinnedMessage && message != null && message.resolvedId == pinnedMessage?.resolvedId,
        )

    fun markedUnread(unread: Int?): ChatPayload = copy(
        markedAsUnread = true,
        newMessages = unread?.let { jsonNumber(it) } ?: newMessages,
    )

    fun withReadMark(userId: Long, mark: Long, clearUnread: Boolean = false): ChatPayload = copy(
        participants = participants + (userId.toString() to jsonNumber(mark)),
        newMessages = if (clearUnread) jsonNumber(0) else newMessages,
        markedAsUnread = !clearUnread && markedAsUnread,
    )

    companion object {
        fun transient(
            id: Long,
            type: String,
            title: String,
            avatarUrl: String?,
            participants: Map<Long, Long> = emptyMap(),
        ): ChatPayload = ChatPayload(
            id = jsonNumber(id),
            type = type,
            title = title,
            baseIconUrl = avatarUrl.orEmpty(),
            participants = participants.mapKeys { it.key.toString() }.mapValues { jsonNumber(it.value) },
        )
    }
}

@Serializable
data class ChatConfigPayload(
    val favIndex: JsonElement? = null,
    val dontDisturbUntil: JsonElement? = null,
) {
    val resolvedFavIndex: Int get() = favIndex.intValue() ?: 0
    val resolvedDontDisturbUntil: Long get() = dontDisturbUntil.longValue() ?: 0L
}

@Serializable
data class LoginConfigPayload(
    val chats: Map<String, ChatConfigPayload> = emptyMap(),
    val chatFolders: ChatFoldersPayload? = null,
    /** The account's privacy and notification settings, keyed as CONFIG (22) takes them. */
    val user: Map<String, JsonElement> = emptyMap(),
    /** The server's settings for this client; `invite-link` is the account's own invite. */
    val server: Map<String, JsonElement> = emptyMap(),
)

@Serializable
data class ChatFoldersPayload(
    @SerialName("FOLDERS") val folders: List<ChatFolderPayload> = emptyList(),
    val foldersOrder: List<JsonElement> = emptyList(),
) {
    fun resolvedOrder(): List<String> = foldersOrder.mapNotNull(JsonElement::textValue)
}

@Serializable
data class ChatFolderPayload(
    val id: JsonElement? = null,
    val title: String? = null,
    val emoji: String? = null,
    val include: List<JsonElement> = emptyList(),
    val filters: List<JsonElement> = emptyList(),
    val options: List<JsonElement> = emptyList(),
    /** The pinned chats, in order; only the all-chats folder carries them. Null when absent. */
    val favorites: List<JsonElement>? = null,
) {
    val resolvedId: String get() = id.textValue().orEmpty()
    fun favoriteIds(): List<Long>? = favorites?.mapNotNull { it.longValue() }
    fun includedChatIds(): Set<Long> = include.mapNotNullTo(LinkedHashSet()) { it.longValue() }
    fun filterValues(): List<String> = filters.mapNotNull(JsonElement::textValue)
}

@Serializable
data class ChatInfoPayload(
    val id: JsonElement? = null,
    val type: String? = null,
    val title: String? = null,
    val baseIconUrl: String? = null,
    val description: String? = null,
    val link: String? = null,
    val participantsCount: Int? = null,
    val owner: JsonElement? = null,
    val participants: JsonElement? = null,
    val adminParticipants: JsonElement? = null,
    val lastMessage: MessageReferencePayload? = null,
    val isSuspended: Boolean? = null,
    val restrictions: JsonElement? = null,
) {
    val resolvedId: Long get() = id.longValue() ?: 0L
    val resolvedOwner: Long get() = owner.longValue() ?: 0L
    fun participantIds(): List<Long> = participantIds(participants)
    fun adminParticipantIds(): List<Long> = participantIds(adminParticipants)
}

@Serializable
data class MessageReferencePayload(
    val id: JsonElement? = null,
) {
    val resolvedId: String? get() = id.textValue()
}

private fun participantIds(source: JsonElement?): List<Long> = when (source) {
    is JsonObject -> buildList {
        source.keys.mapNotNullTo(this) { it.toLongOrNull() }
        if (isEmpty()) {
            source.values.mapNotNullTo(this) { value ->
                (value as? JsonObject)?.get("id").longValue()
            }
        }
    }
    is JsonArray -> source.mapNotNull { value ->
        (value as? JsonObject)?.get("id").longValue() ?: value.longValue()
    }
    else -> emptyList()
}

@Serializable
data class ChatMembersResponse(
    val members: List<ChatMemberPayload> = emptyList(),
    val marker: JsonElement? = null,
) {
    val resolvedMarker: Long? get() = marker.longValue()
}

@Serializable
data class ChatMemberPayload(
    val contact: ContactPayload? = null,
    val presence: ContactPresencePayload? = null,
)

/**
 * CHAT_HISTORY (49) asked for the scheduled queue instead of the history. Its own shape: the
 * server wants `from: 1` and a backward window, not a point in time.
 */
@Serializable
data class DelayedMessagesRequest(
    val chatId: Long,
    val from: Long,
    val forward: Int,
    val backward: Int,
    val forwardTime: Long,
    val backwardTime: Long,
    val getChat: Boolean,
    val getMessages: Boolean,
    val interactive: Boolean,
    val itemType: String,
) {
    companion object {
        /**
         * No field may carry a default: `encodeDefaults = false` would drop every false.
         *
         * Deviation from the original, which asks for a BACKWARD window and gets nothing back:
         * a scheduled message is in the future, so the queue has to be walked FORWARD from the
         * start of time. Checked against the live server.
         */
        fun of(chatId: Long, count: Int = 150) = DelayedMessagesRequest(
            chatId = chatId,
            from = 1,
            forward = count,
            backward = 0,
            forwardTime = 0,
            backwardTime = 0,
            getChat = false,
            getMessages = true,
            interactive = true,
            itemType = "DELAYED",
        )
    }
}

/**
 * Plain typing carries the chat alone: the server rejects an unknown `type` with a
 * validation error and then closes the connection, and there is no name for "text".
 * Only sticker picking and file sending name themselves.
 */
@Serializable
data class TypingRequest(
    val chatId: Long,
    val type: String? = null,
)

@Serializable
data class ChatMessageSearchResponse(
    val result: List<MessageSearchHitPayload> = emptyList(),
    val total: Int? = null,
    val marker: Int? = null,
)

@Serializable
data class MessageSearchHitPayload(
    val message: ContentMessagePayload? = null,
    val highlights: List<String> = emptyList(),
)

@Serializable
data class FolderUpdateResponse(
    val folder: ChatFolderPayload? = null,
)

@Serializable
data class ChatReactionsStatePayload(
    val isActive: Boolean = true,
    val updateTime: JsonElement? = null,
) {
    val resolvedUpdateTime: Long get() = updateTime.longValue() ?: 0L
}

