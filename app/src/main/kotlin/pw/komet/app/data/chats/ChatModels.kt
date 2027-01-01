package pw.komet.app.data.chats

enum class OwnStatus { SENDING, SENT, READ, ERROR }

enum class AttachmentPreview {
    Photo, Video, VideoNote, Voice, File, Sticker, Link, Poll, Location, Contact, Unknown,
}

enum class ControlEvent {
    Created, Joined, Left, Removed, Pinned, TitleChanged, IconChanged, Unknown,
}

enum class CallPreview {
    GroupVoice, GroupVideo, MissedVoice, MissedVideo, Voice, Video,
}

/** Classified here, labelled from resources at render time. */
sealed interface MessagePreview {
    data object Empty : MessagePreview

    data class Text(val text: String) : MessagePreview

    /** Encrypted with a key this device does not have. */
    data object Unreadable : MessagePreview

    data class Attachment(val kind: AttachmentPreview, val detail: String? = null, val caption: String? = null) : MessagePreview

    data class Control(val text: String?, val event: ControlEvent) : MessagePreview

    data class Call(val kind: CallPreview) : MessagePreview

    data class Forwarded(val inner: MessagePreview) : MessagePreview
}

/** [title] is null while the peer name is unresolved; the UI supplies the fallback. */
data class ChatPreview(
    val id: Long,
    val title: String?,
    val preview: MessagePreview = MessagePreview.Empty,
    val senderName: String? = null,
    val lastMessageTime: Long = 0L,
    val avatarUrl: String? = null,
    val unreadCount: Int = 0,
    val isMuted: Boolean = false,
    val isVerified: Boolean = false,
    val isPinned: Boolean = false,
    val isOnline: Boolean = false,
    /** The other side of a dialog, whose status the online dot follows. */
    val peerId: Long? = null,
    val isSavedMessages: Boolean = false,
    val draft: String? = null,
    val ownStatus: OwnStatus? = null,
    val markedAsUnread: Boolean = false,
    val dontDisturbUntil: Long = if (isMuted) -1L else 0L,
    val lastEventTime: Long = lastMessageTime,
    val isChannel: Boolean = false,
) {
    val hasUnread: Boolean get() = unreadCount > 0 || markedAsUnread
}

data class CommonGroup(val id: Long, val title: String?, val avatarUrl: String?, val members: Int)

data class CommonGroupsPage(val groups: List<CommonGroup>, val nextMarker: String?)

/** [chatIds] is null for the synthetic "all chats" folder. */
data class ChatFolder(
    val id: String,
    val title: String,
    val chatIds: List<Long>?,
    val isAllChats: Boolean = false,
)

/** What the bar above the message list shows, and where tapping it goes. */
data class PinnedMessage(val id: Long, val preview: MessagePreview, val time: Long)

data class ChatMeta(
    val id: Long,
    val type: String,
    val title: String?,
    val avatarUrl: String?,
    val otherId: Long?,
    val verified: Boolean,
    val participants: Map<Long, Long>,
    val participantsCount: Int,
    val unreadCount: Int,
    val isSavedMessages: Boolean,
    val pinned: PinnedMessage? = null,
    val canPin: Boolean = false,
    val lastMentionId: Long = 0L,
    val commentsEnabled: Boolean = false,
    val hidePinnedMessage: Boolean = false,
    val groupCall: ChatGroupCall? = null,
    val canStartGroupCall: Boolean = false,
    val bot: BotDialog? = null,
) {
    val visiblePin: PinnedMessage? get() = if (hidePinnedMessage) null else pinned
    val canEnterGroupCall: Boolean get() = canStartGroupCall || groupCall != null
}

data class ChatGroupCall(
    val conversationId: String,
    val joinLink: String?,
    val participants: Int?,
    val previewIds: List<Long>,
    val startedAt: Long?,
    val callType: String?,
)

const val ALL_CHATS_FOLDER_ID = "all.chat.folder"

/** The archive is this hidden folder on the server, as MAX's Android client keeps it. */
const val ARCHIVE_FOLDER_ID = "chat.archive.folder"
