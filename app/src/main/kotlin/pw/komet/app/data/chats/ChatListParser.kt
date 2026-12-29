package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.protocol.textValue
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.ChatConfigPayload
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContactPresencePayload
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.data.contacts.ContactRef

class ParsedChat(
    val id: Long,
    val type: String,
    val options: Set<String>,
    val favIndex: Int,
    val lastEventTime: Long,
    val preview: ChatPreview,
    val owner: Long = 0L,
    val adminIds: Set<Long> = emptySet(),
)

/** A port of the Dart `parseChatRow`; pure, so it is covered by unit tests. */
object ChatListParser {
    fun parse(
        chat: ChatPayload,
        myId: Long,
        chatsConfig: Map<String, ChatConfigPayload>,
        presence: Map<String, ContactPresencePayload>,
        contact: (Long) -> ContactRef?,
        now: Long = System.currentTimeMillis(),
    ): ParsedChat? {
        val id = chat.resolvedIdOrNull ?: return null
        if (chat.status == "HIDDEN") return null
        val type = chatType(chat)
        val participants = chat.participantMarks()
        val isDialog = type == "DIALOG"
        val otherId = if (isDialog) otherParticipant(participants, myId) else null
        val peer = otherId?.let(contact)
        val options = if (isDialog) emptySet() else chat.enabledOptions()
        val lastMessage = chat.lastMessage
        val lastMessageTime = lastMessage?.resolvedTime ?: 0L
        val lastSender = lastMessage?.resolvedSender ?: 0L
        val config = chatsConfig[id.toString()]
        val favIndex = config?.resolvedFavIndex ?: 0

        val preview = ChatPreview(
            id = id,
            title = if (isDialog) peer?.name else chat.title?.takeIf { it.isNotEmpty() },
            preview = lastMessage?.let(::previewOf) ?: MessagePreview.Empty,
            senderName = if (!isDialog && lastSender != 0L) contact(lastSender)?.name else null,
            lastMessageTime = lastMessageTime,
            lastEventTime = chat.resolvedLastEventTime,
            avatarUrl = if (isDialog) peer?.avatarUrl else chat.baseIconUrl?.ifEmpty { null },
            unreadCount = chat.resolvedUnreadCount,
            markedAsUnread = chat.markedAsUnread,
            dontDisturbUntil = config?.resolvedDontDisturbUntil ?: 0L,
            isMuted = isMuted(config?.resolvedDontDisturbUntil ?: 0L, now),
            isVerified = peer?.verified ?: (!isDialog && "OFFICIAL" in options),
            isPinned = favIndex > 0,
            isOnline = otherId != null && presence[otherId.toString()]?.resolvedStatus == 1,
            peerId = otherId,
            isSavedMessages = id == 0L,
            isChannel = type == "CHANNEL",
            ownStatus = ownStatus(id, myId, lastSender, lastMessageTime, participants),
        )
        return ParsedChat(
            id = id,
            type = type,
            options = options,
            favIndex = favIndex,
            lastEventTime = chat.resolvedLastEventTime,
            preview = preview,
            owner = chat.resolvedOwner,
            adminIds = chat.adminIds(),
        )
    }

    fun meta(chat: ChatPayload, chatId: Long, myId: Long, contact: (Long) -> ContactRef?): ChatMeta {
        val type = chatType(chat)
        val isDialog = type == "DIALOG"
        val participants = chat.participantMarks()
        val otherId = if (isDialog) otherParticipant(participants, myId) else null
        val peer = otherId?.let(contact)
        val group = (type == "CHAT" || type == "GROUP_CHAT") && chatId != 0L &&
            (chat.status == null || chat.status == "ACTIVE")
        return ChatMeta(
            id = chatId,
            type = type,
            title = if (isDialog) {
                peer?.name ?: chat.title?.takeIf { it.isNotEmpty() }
            } else {
                chat.title?.takeIf { it.isNotEmpty() }
            },
            avatarUrl = if (isDialog) {
                peer?.avatarUrl ?: chat.baseIconUrl?.ifEmpty { null } ?: chat.baseUrl?.ifEmpty { null }
            } else {
                chat.baseIconUrl?.ifEmpty { null }
            },
            otherId = otherId,
            verified = peer?.verified ?: (!isDialog && "OFFICIAL" in chat.enabledOptions()),
            participants = participants,
            participantsCount = chat.resolvedParticipantsCount,
            unreadCount = chat.resolvedUnreadCount,
            isSavedMessages = chatId == 0L,
            pinned = pinnedMessage(chat.pinnedMessage),
            hidePinnedMessage = chat.hidePinnedMessage,
            canPin = canPinMessages(type, chat, myId),
            lastMentionId = chat.lastMentionMessageId.longValue()?.takeIf { it > 0 } ?: 0L,
            commentsEnabled = type == "CHANNEL" && "COMMENTS" in chat.enabledOptions(),
            groupCall = if (group) groupCall(chat) else null,
            canStartGroupCall = group && ("ONLY_ADMIN_CAN_CALL" !in chat.enabledOptions() ||
                chat.resolvedOwner == myId || myId in chat.adminIds()),
        )
    }

    private fun groupCall(chat: ChatPayload): ChatGroupCall? {
        val room = chat.videoConversation as? JsonObject ?: return null
        return ChatGroupCall(
            conversationId = room["conversationId"].textValue()?.takeIf { it.isNotBlank() } ?: return null,
            joinLink = room["joinLink"].textValue()?.takeIf { it.isNotBlank() },
            participants = room["approxParticipantsCount"].intValue()?.takeIf { it >= 0 },
            previewIds = (room["previewParticipantIds"] as? JsonArray).orEmpty()
                .mapNotNull { it.longValue()?.takeIf { id -> id > 0L } }.distinct(),
            startedAt = room["startedAt"].longValue(),
            callType = room["callType"].textValue(),
        )
    }

    fun order(chats: List<ParsedChat>): List<ParsedChat> = chats.sortedWith(
        compareByDescending<ParsedChat> { it.favIndex > 0 }
            .thenBy { if (it.favIndex > 0) it.favIndex else Int.MAX_VALUE }
            .thenByDescending { it.lastEventTime },
    )

    fun dialogPeers(chats: List<ChatPayload>, myId: Long): Set<Long> =
        chats.mapNotNullTo(HashSet()) { chat ->
            if (chatType(chat) == "DIALOG") otherParticipant(chat.participantMarks(), myId) else null
        }

    fun chatType(chat: ChatPayload): String = chat.type.orEmpty().ifEmpty { "DIALOG" }

    fun otherParticipant(participants: Map<Long, Long>, myId: Long): Long? =
        participants.keys.firstOrNull { it != myId }

    private fun ownStatus(
        chatId: Long,
        myId: Long,
        sender: Long,
        lastMessageTime: Long,
        participants: Map<Long, Long>,
    ): OwnStatus? {
        if (chatId == 0L || sender != myId || sender == 0L) return null
        val readByPeer = participants.any { (id, mark) ->
            id != myId && lastMessageTime != 0L && mark >= lastMessageTime
        }
        return if (readByPeer) OwnStatus.READ else OwnStatus.SENT
    }

    fun isMuted(dontDisturbUntil: Long, now: Long): Boolean = when {
        dontDisturbUntil == 0L -> false
        dontDisturbUntil < 0L -> true
        else -> dontDisturbUntil > now
    }

    private fun pinnedMessage(message: ContentMessagePayload?): PinnedMessage? {
        val id = message?.resolvedId?.toLongOrNull() ?: return null
        return PinnedMessage(id = id, preview = previewOf(message), time = message.resolvedTime)
    }

    /** Only groups pin, and only their admins unless the chat lets everyone. */
    private fun canPinMessages(type: String, chat: ChatPayload, myId: Long): Boolean {
        if (type != "CHAT" && type != "GROUP") return false
        val options = chat.enabledOptions()
        return chat.resolvedOwner == myId ||
            myId in chat.adminIds() ||
            "ALL_CAN_PIN_MESSAGE" in options
    }

    fun previewOf(message: ContentMessagePayload): MessagePreview {
        val link = message.link
        if (link?.type.equals("FORWARD", ignoreCase = true)) {
            return MessagePreview.Forwarded(link?.message?.let(::bodyPreview) ?: MessagePreview.Empty)
        }
        return bodyPreview(message)
    }

    private fun bodyPreview(message: ContentMessagePayload): MessagePreview {
        message.text?.takeIf { it.isNotEmpty() }?.let { return MessagePreview.Text(it) }
        return attachmentsPreview(message.attaches) ?: MessagePreview.Empty
    }

    fun attachmentsPreview(attaches: List<ContentAttachmentPayload>): MessagePreview? {
        val attach = attaches.firstOrNull {
            !it.type.equals("INLINE_KEYBOARD", ignoreCase = true)
        } ?: return null
        return attachmentPreview(attach)
    }

    private fun attachmentPreview(attach: ContentAttachmentPayload): MessagePreview =
        when (attach.type?.uppercase()) {
            "PHOTO" -> MessagePreview.Attachment(AttachmentPreview.Photo)
            "VIDEO" -> MessagePreview.Attachment(
                if (attach.resolvedVideoType == 1) AttachmentPreview.VideoNote else AttachmentPreview.Video,
            )
            "AUDIO" -> MessagePreview.Attachment(AttachmentPreview.Voice)
            "FILE" -> MessagePreview.Attachment(AttachmentPreview.File, attach.name?.takeIf { it.isNotEmpty() })
            "STICKER" -> MessagePreview.Attachment(AttachmentPreview.Sticker)
            "SHARE" -> MessagePreview.Attachment(AttachmentPreview.Link, attach.title?.takeIf { it.isNotEmpty() })
            "POLL" -> MessagePreview.Attachment(AttachmentPreview.Poll, attach.title?.takeIf { it.isNotEmpty() })
            "LOCATION" -> MessagePreview.Attachment(AttachmentPreview.Location)
            "CONTACT" -> MessagePreview.Attachment(AttachmentPreview.Contact)
            "CONTROL" -> controlPreview(attach)
            "CALL" -> MessagePreview.Call(callPreview(attach))
            else -> MessagePreview.Attachment(AttachmentPreview.Unknown)
        }

    private fun controlPreview(control: ContentAttachmentPayload): MessagePreview.Control {
        val text = control.title?.takeIf { it.isNotEmpty() }
            ?: control.shortMessage?.takeIf { it.isNotEmpty() }
        val event = when (control.event) {
            "new" -> ControlEvent.Created
            "add", "joinByLink" -> ControlEvent.Joined
            "leave" -> ControlEvent.Left
            "remove" -> ControlEvent.Removed
            "pin" -> ControlEvent.Pinned
            "title", "changeTitle" -> ControlEvent.TitleChanged
            "icon", "changeIcon" -> ControlEvent.IconChanged
            else -> ControlEvent.Unknown
        }
        return MessagePreview.Control(text, event)
    }

    private fun callPreview(call: ContentAttachmentPayload): CallPreview {
        val video = call.callType.equals("VIDEO", ignoreCase = true)
        val failed = call.resolvedDuration == 0L || call.hangupType in FAILED_HANGUPS
        return when {
            call.hasJoinLink -> if (video) CallPreview.GroupVideo else CallPreview.GroupVoice
            failed -> if (video) CallPreview.MissedVideo else CallPreview.MissedVoice
            else -> if (video) CallPreview.Video else CallPreview.Voice
        }
    }

    private val FAILED_HANGUPS = setOf("CANCELED", "REJECTED", "MISSED")
}

class ParsedFolder(
    val id: String,
    val title: String,
    val include: Set<Long>,
    val filters: List<Int>,
)

object FolderParser {
    fun parse(folder: ChatFolderPayload): ParsedFolder? {
        val id = folder.resolvedId.ifEmpty { return null }
        val rawTitle = folder.title.orEmpty()
        val title = folder.emoji?.takeIf { it.isNotEmpty() }?.let { "$it $rawTitle".trim() } ?: rawTitle
        return ParsedFolder(
            id = id,
            title = title,
            include = folder.includedChatIds(),
            filters = folder.filterValues().mapNotNull(::filterCode),
        )
    }

    fun isAllFolder(folder: ParsedFolder): Boolean =
        folder.id == ALL_CHATS_FOLDER_ID ||
            folder.title.trim().lowercase() in ALL_FOLDER_TITLES

    /**
     * The three kinds of filter do not combine the same way: a chat has to be one of the
     * named types, and one of the named roles, but satisfy EVERY restriction. Folding them
     * all into one "any" makes "unread channels" mean "unread OR channel".
     */
    fun matches(chat: ParsedChat, folder: ParsedFolder, myId: Long, contactIds: Set<Long>): Boolean {
        if (chat.id !in folder.include) {
            val types = folder.filters.filter { it in TYPE_FILTERS }
            if (types.isEmpty()) {
                if (!narrowsAllChats(folder)) return false
            } else if (types.none { matchesType(it, chat, myId, contactIds) }) {
                return false
            }
        }
        val roles = folder.filters.filter { it in ROLE_FILTERS }
        if (roles.isNotEmpty() && roles.none { matchesRole(it, chat, myId) }) return false
        return folder.filters.filter { it in RESTRICTION_FILTERS }
            .all { matchesRestriction(it, chat) }
    }

    /**
     * The original's `_narrowsAllChats`: a folder naming no type and no chat, but a known
     * restriction or a role ("Новые" is unread alone), picks from every chat — without it such a
     * folder was always empty.
     */
    private fun narrowsAllChats(folder: ParsedFolder): Boolean =
        folder.include.isEmpty() && folder.filters.any { it in KNOWN_RESTRICTIONS || it in ROLE_FILTERS }

    private fun matchesType(
        filter: Int,
        chat: ParsedChat,
        myId: Long,
        contactIds: Set<Long>,
    ): Boolean {
        val isDialog = chat.type == "DIALOG"
        val isBot = isDialog && "BOT" in chat.options
        val peerId = if (isDialog) chat.id xor myId else null
        val isSelf = peerId == myId
        val isContact = isDialog && !isSelf && peerId != null && peerId in contactIds
        return when (filter) {
            FILTER_CHANNEL -> chat.type == "CHANNEL"
            FILTER_GROUP -> chat.type == "CHAT" || chat.type == "GROUP"
            FILTER_DIALOG -> isDialog
            FILTER_CONTACT -> isDialog && !isBot && isContact
            FILTER_NOT_CONTACT -> isDialog && !isBot && !isSelf && !isContact
            FILTER_BOT -> isBot
            else -> false
        }
    }

    private fun matchesRole(filter: Int, chat: ParsedChat, myId: Long): Boolean = when (filter) {
        FILTER_OWNER -> chat.owner == myId
        FILTER_ADMIN -> chat.owner == myId || myId in chat.adminIds
        else -> false
    }

    /** Unknown restrictions restrict nothing, as in the original. */
    private fun matchesRestriction(filter: Int, chat: ParsedChat): Boolean = when (filter) {
        FILTER_UNREAD -> chat.preview.hasUnread
        FILTER_READ -> !chat.preview.hasUnread
        FILTER_MUTED -> chat.preview.isMuted
        FILTER_NOT_MUTED -> !chat.preview.isMuted
        else -> true
    }

    private fun filterCode(raw: String): Int? = raw.toIntOrNull() ?: when (raw) {
        "UNREAD" -> FILTER_UNREAD
        "READ" -> FILTER_READ
        "CHANNEL" -> FILTER_CHANNEL
        "GROUP", "CHAT" -> FILTER_GROUP
        "DIALOG" -> FILTER_DIALOG
        "OWNER" -> FILTER_OWNER
        "ADMIN" -> FILTER_ADMIN
        "MUTED" -> FILTER_MUTED
        "CONTACT" -> FILTER_CONTACT
        "NOT_CONTACT" -> FILTER_NOT_CONTACT
        "BOT" -> FILTER_BOT
        "NOT_MUTED" -> FILTER_NOT_MUTED
        "MARKED_UNREAD" -> FILTER_MARKED_UNREAD
        "ORG" -> FILTER_ORG
        else -> null
    }

    private val ALL_FOLDER_TITLES = setOf("все", "все чаты", "all", "all chats")

    private const val FILTER_UNREAD = 0
    private const val FILTER_READ = 1
    private const val FILTER_CHANNEL = 2
    private const val FILTER_GROUP = 3
    private const val FILTER_DIALOG = 4
    private const val FILTER_OWNER = 5
    private const val FILTER_ADMIN = 6
    private const val FILTER_MUTED = 7
    private const val FILTER_CONTACT = 8
    private const val FILTER_NOT_CONTACT = 9
    private const val FILTER_BOT = 10
    private const val FILTER_NOT_MUTED = 11
    private const val FILTER_MARKED_UNREAD = 12
    private const val FILTER_ORG = 13

    private val TYPE_FILTERS = setOf(
        FILTER_CONTACT,
        FILTER_NOT_CONTACT,
        FILTER_GROUP,
        FILTER_CHANNEL,
        FILTER_BOT,
        FILTER_DIALOG,
        FILTER_ORG,
    )
    private val ROLE_FILTERS = setOf(FILTER_OWNER, FILTER_ADMIN)
    private val KNOWN_RESTRICTIONS = setOf(FILTER_UNREAD, FILTER_READ, FILTER_MUTED, FILTER_NOT_MUTED)
    private val RESTRICTION_FILTERS = setOf(
        FILTER_UNREAD,
        FILTER_READ,
        FILTER_MUTED,
        FILTER_NOT_MUTED,
        FILTER_MARKED_UNREAD,
    )
}
