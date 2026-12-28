package pw.komet.app.frontend.chats.chat

import pw.komet.app.data.stories.StoryOwner
import pw.komet.app.data.stories.StoryParser
import pw.komet.app.data.chats.Poll

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.backend.protocol.MessageLinkPayload
import pw.komet.app.backend.protocol.textValue
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.doubleValue
import pw.komet.app.data.chats.ChatListParser
import pw.komet.app.data.chats.MessagePreview
import pw.komet.app.data.downloads.FileDownloadRequest
import pw.komet.app.data.media.FileAddress
import pw.komet.app.data.media.VideoSources
import pw.komet.app.ui.format.FormatRange
import pw.komet.app.ui.format.MessageLinks
import pw.komet.app.ui.format.TextFormat

@Immutable
data class ReplyPreview(
    val messageId: String,
    val senderId: Long,
    val text: String,
    val formats: List<FormatRange> = emptyList(),
    val preview: MessagePreview = MessagePreview.Empty,
    /** Bounds how far back history has to be walked when the quote is followed. */
    val time: Long = 0L,
    val encryption: MessageEncryption = MessageEncryption.None,
)

/** How the text of a message reached the screen in an encrypted chat. */
enum class MessageEncryption { None, Decrypted, WrongKey }

enum class ControlKind { System, Created, Added, Removed, Left, JoinedByLink, Pinned, Renamed, PhotoChanged, Other }

/** Kept structured: the sentence is assembled in the UI so names resolve late. */
@Immutable
data class ControlMessage(
    val kind: ControlKind,
    val senderId: Long,
    val userIds: List<Long>,
    val title: String?,
)

/** The SHARE attach: what the server already resolved about a link in the message. */
@Immutable
data class LinkPreview(
    val url: String,
    val title: String?,
    val description: String?,
    val host: String?,
    val imageUrl: String?,
)

/** Who a forwarded message came from; the name is resolved late, as everywhere else. */
@Immutable
data class ForwardedFrom(
    val senderId: Long,
    val name: String?,
    val avatarUrl: String?,
    val isChannel: Boolean,
    val chatId: Long?,
    val messageId: String?,
    val time: Long,
)

@Immutable
data class CallAttach(
    val isVideo: Boolean,
    val isGroup: Boolean,
    val missed: Boolean,
    val durationMs: Long,
)

/**
 * A voice message. [url] is signed and expires, so it is read from the message each time
 * rather than kept; [wave] is empty when the server sent no amplitudes, which is common.
 */
@Immutable
data class VoiceAttach(
    val audioId: Long,
    val url: String?,
    val durationMs: Long,
    val wave: List<Int>,
)

/** A FILE attach. [fileId] is 0 while it is still on its way up. */
@Immutable
data class FileAttach(
    val fileId: Long,
    val name: String,
    val size: Long,
    val commentPostId: Long? = null,
) {
    fun downloadRequest(accountId: Long, chatId: Long, message: ChatMessage, sourceName: String): FileDownloadRequest {
        val messageId = message.id
        return FileDownloadRequest(
            accountId, fileId, name, size, chatId, messageId, message.time, sourceName,
            resolveUrl = { FileAddress.url(chatId, messageId.toLongOrNull() ?: 0L, fileId, commentPostId) },
        )
    }
}

/** A STICKER: a picture drawn without a bubble, animated when the server names a Lottie. */
data class StickerAttach(
    val url: String?,
    val lottieUrl: String?,
    val stickerId: String?,
)

/**
 * A POLL carries its id only; the question, answers and results come from `PollRepository`.
 * A poll still in the queue has no id yet and is drawn from its [draft].
 */
data class PollAttach(
    val pollId: Long,
    val title: String?,
    val draft: Poll? = null,
)

/** A shared CONTACT card. */
data class ContactCardAttach(
    val contactId: Long?,
    val firstName: String?,
    val lastName: String?,
    val name: String?,
    val phone: String?,
    val photoUrl: String?,
) {
    /** The original's `resolvedName`: first and last name, else the name given, else nothing. */
    val displayName: String?
        get() = listOfNotNull(firstName?.trim(), lastName?.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .ifEmpty { name?.trim()?.ifEmpty { null } }

    val nameForAdd: String get() = firstName?.trim()?.ifEmpty { null } ?: displayName.orEmpty()
}

/** A LOCATION: a point, with the place's name and address when the sender's app gave them. */
data class LocationAttach(
    val latitude: Double?,
    val longitude: Double?,
    val zoom: Double?,
    val title: String?,
    val address: String?,
)

enum class MediaKind { PHOTO, VIDEO }

@Immutable
data class MediaAttach(
    val kind: MediaKind,
    val url: String?,
    val previewBytes: ByteArray?,
    val width: Int,
    val height: Int,
    val videoId: Long,
    val videoToken: String?,
    val thumbnailUrl: String?,
    val durationMs: Long,
    val isNote: Boolean,
    val identity: String? = null,
    /** For a GIF, the MP4 it plays; null for every other picture. */
    val gifUrl: String? = null,
    val commentPostId: Long? = null,
) {
    val canResolveVideo: Boolean get() = videoId != 0L && (commentPostId != null || !videoToken.isNullOrEmpty())

    suspend fun videoSources(chatId: Long, messageId: String) =
        VideoSources.fetch(chatId, messageId, videoId, videoToken, commentPostId)

    override fun equals(other: Any?): Boolean =
        other is MediaAttach && other.kind == kind && other.url == url &&
            other.videoId == videoId && other.thumbnailUrl == thumbnailUrl &&
            other.commentPostId == commentPostId && other.videoToken == videoToken
    override fun hashCode(): Int = (url ?: thumbnailUrl ?: videoId.toString()).hashCode()
    override fun toString(): String = "MediaAttach(kind=$kind, videoId=$videoId)"
}

/** A button a bot put under its message. [kind] decides what pressing it does. */
/**
 * As MAX 26.43.0 reads them: [Callback] (CALLBACK and CHAT) goes to the bot (118),
 * [Message] sends its label to the chat, [RequestContact] is pressed (118) once the user agrees to
 * share the number, [RequestLocation] shows the current place and sends it on Send.
 */
enum class InlineButtonKind { Callback, Message, Link, Clipboard, OpenApp, RequestContact, RequestLocation }

@Immutable
data class InlineButton(
    val kind: InlineButtonKind,
    val text: String,
    val url: String?,
    val payload: String?,
    val contactId: Long? = null,
    val webApp: String? = null,
    /** The server's own type, place and column, which a press names; buttons left out do not move them. */
    val type: String = "CALLBACK",
    val row: Int = 0,
    val column: Int = 0,
)

/** [callbackId] is what a Callback button is answered with; without it it cannot be pressed. */
@Immutable
data class InlineKeyboard(
    val callbackId: String?,
    val rows: List<List<InlineButton>>,
)

@Immutable
data class MessageReaction(val emoji: String, val count: Int)

/** A person who has read the message, and the reaction they left on it. */
data class MessageReader(
    val id: Long,
    val name: String?,
    val avatarUrl: String?,
    val reaction: String?,
)

data class StoryReply(
    val owner: StoryOwner?,
    val storyId: Long,
    val previewUrl: String?,
    val expirationTime: Long,
) {
    fun availableAt(now: Long): Boolean =
        owner != null && storyId != 0L && previewUrl != null && now <= expirationTime
}

@Immutable
data class ChatMessage(
    val id: String,
    val senderId: Long,
    val text: String,
    val time: Long,
    val status: String?,
    val attachPreview: MessagePreview?,
    val control: ControlMessage?,
    val reply: ReplyPreview?,
    val forwarded: ForwardedFrom?,
    val media: List<MediaAttach> = emptyList(),
    val reactions: List<MessageReaction> = emptyList(),
    val yourReaction: String? = null,
    val linkPreview: LinkPreview? = null,
    val call: CallAttach? = null,
    val encryption: MessageEncryption = MessageEncryption.None,
    val formats: List<FormatRange> = emptyList(),
    val keyboard: InlineKeyboard? = null,
    val file: FileAttach? = null,
    val voice: VoiceAttach? = null,
    val sticker: StickerAttach? = null,
    val poll: PollAttach? = null,
    val contact: ContactCardAttach? = null,
    val location: LocationAttach? = null,
    val storyReply: StoryReply? = null,
    val asChannel: Boolean = false,
    /** An end-to-end photo's ticket, opening the `.kce` file this message carries. */
    val photoTicket: ByteArray? = null,
) {
    val isControl: Boolean get() = control != null
    val edited: Boolean get() = status == "EDITED"
    val sending: Boolean get() = status == "sending" || status == "pending"
    val failed: Boolean get() = status == "error"
}

fun parseChatMessage(message: ContentMessagePayload, commentPostId: Long? = null): ChatMessage? {
    val id = message.resolvedId ?: return null
    val attaches = message.attaches
    val control = attaches.firstOrNull { it.type.equals("CONTROL", ignoreCase = true) }
    val link = message.link
    val linkType = link?.type?.uppercase()

    val forwardedLink = link?.takeIf { linkType == "FORWARD" }
    val forwarded = forwardedLink?.let(::parseForwarded)
    val forwardedAttaches = forwardedLink?.message?.attaches.orEmpty()
    val forwardedText = forwardedLink?.message?.text?.ifEmpty { null }
    val text = forwardedText ?: message.text.orEmpty()
    val elements = if (forwardedText != null) {
        forwardedLink?.message?.elements.orEmpty()
    } else {
        message.elements
    }

    val reply = if (linkType == "REPLY") parseReply(link) else null
    val ownAttaches = attaches.ifEmpty { forwardedAttaches }
    val media = parseMedia(ownAttaches, commentPostId)
    val share = ownAttaches.firstOrNull { it.type.equals("SHARE", ignoreCase = true) }
        ?.let(::parseLinkPreview)
    val call = ownAttaches.firstOrNull { it.type.equals("CALL", ignoreCase = true) }
        ?.let(::parseCall)
    val keyboard = ownAttaches
        .firstOrNull { it.type.equals("INLINE_KEYBOARD", ignoreCase = true) }
        ?.let(::parseKeyboard)
    val file = ownAttaches
        .firstOrNull { it.type.equals("FILE", ignoreCase = true) }
        ?.let { parseFile(it, commentPostId) }
    val voice = ownAttaches
        .firstOrNull { it.type.equals("AUDIO", ignoreCase = true) }
        ?.let(::parseVoice)
    val sticker = ownAttaches.firstOrNull { it.type.equals("STICKER", ignoreCase = true) }?.let(::parseSticker)
    val poll = ownAttaches.firstOrNull { it.type.equals("POLL", ignoreCase = true) }?.let(::parsePoll)
    val contact = ownAttaches.firstOrNull { it.type.equals("CONTACT", ignoreCase = true) }?.let(::parseContact)
    val location = ownAttaches.firstOrNull { it.type.equals("LOCATION", ignoreCase = true) }?.let(::parseLocation)

    val storyReply = ownAttaches.firstOrNull { it.type.equals("STORY_REPLY", ignoreCase = true) }?.let {
        StoryReply(StoryParser.owner(it.owner), it.storyId.longValue() ?: 0L,
            it.previewUrl?.takeIf(String::isNotBlank), it.expirationTime.longValue() ?: 0L)
    }

    return ChatMessage(
        id = id,
        senderId = message.resolvedSender,
        text = text,
        time = message.resolvedTime,
        status = message.status?.ifEmpty { null },
        attachPreview = if (
            control == null && media.isEmpty() && share == null && call == null &&
                file == null && voice == null && sticker == null && poll == null &&
                contact == null && location == null && storyReply == null
        ) {
            attachPreview(ownAttaches)
        } else {
            null
        },
        control = control?.let { parseControl(it, message.resolvedSender) },
        reply = reply,
        forwarded = forwarded,
        media = media,
        reactions = message.reactionInfo?.counters.orEmpty().mapNotNull { counter ->
            counter.reaction?.takeIf { it.isNotEmpty() }?.let {
                MessageReaction(it, counter.resolvedCount)
            }
        },
        yourReaction = message.reactionInfo?.yourReaction?.takeIf { it.isNotEmpty() },
        linkPreview = share,
        call = call,
        formats = parseFormats(elements),
        keyboard = keyboard,
        file = file,
        voice = voice,
        sticker = sticker,
        poll = poll,
        contact = contact,
        location = location,
        storyReply = storyReply,
        asChannel = message.type == "CHANNEL" || message.type == "CHANNEL_ADMIN",
    )
}

private fun parseSticker(attach: ContentAttachmentPayload): StickerAttach? {
    val url = (attach.url ?: attach.baseUrl)?.takeIf { it.isNotEmpty() }
    val lottie = attach.lottieUrl?.takeIf { it.isNotEmpty() }
    if (url == null && lottie == null) return null
    return StickerAttach(url = url, lottieUrl = lottie, stickerId = attach.stickerId.textValue())
}

private fun parsePoll(attach: ContentAttachmentPayload): PollAttach? {
    val id = (attach.pollId ?: attach.id).longValue() ?: return null
    if (id == 0L) return null
    return PollAttach(id, (attach.title ?: attach.question)?.takeIf { it.isNotEmpty() })
}

private fun parseContact(attach: ContentAttachmentPayload) = ContactCardAttach(
    contactId = attach.contactId.longValue() ?: attach.userId.textValue()?.trim()?.toLongOrNull(),
    firstName = attach.firstName,
    lastName = attach.lastName,
    name = attach.name,
    phone = attach.phoneNumber.textValue()?.takeIf { it.isNotEmpty() },
    photoUrl = (attach.photoUrl ?: attach.baseUrl)?.takeIf { it.isNotEmpty() },
)

private fun parseLocation(attach: ContentAttachmentPayload) = LocationAttach(
    latitude = attach.latitude.doubleValue(),
    longitude = attach.longitude.doubleValue(),
    zoom = attach.zoom.doubleValue(),
    title = attach.title?.takeIf { it.isNotEmpty() },
    address = attach.address?.takeIf { it.isNotEmpty() },
)

private fun parseVoice(attach: ContentAttachmentPayload) = VoiceAttach(
    audioId = attach.resolvedAudioIdentity?.toLongOrNull() ?: 0L,
    url = attach.url?.takeIf { it.isNotEmpty() },
    durationMs = attach.resolvedDuration,
    wave = attach.waveAmplitudes(),
)

private fun parseFile(attach: ContentAttachmentPayload, commentPostId: Long?) = FileAttach(
    fileId = attach.resolvedFileId,
    name = attach.name?.takeIf { it.isNotEmpty() }.orEmpty(),
    size = attach.resolvedSize,
    commentPostId = commentPostId,
)

private fun parseKeyboard(attach: ContentAttachmentPayload): InlineKeyboard? {
    val rows = attach.keyboard?.buttons.orEmpty().mapIndexed { rowIndex, row ->
        row.mapIndexedNotNull { columnIndex, button ->
            val text = button.text?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
            val type = button.type?.uppercase() ?: "CALLBACK"
            InlineButton(
                kind = when (type) {
                    "LINK" -> InlineButtonKind.Link
                    "CLIPBOARD" -> InlineButtonKind.Clipboard
                    "OPEN_APP" -> InlineButtonKind.OpenApp
                    "MESSAGE" -> InlineButtonKind.Message
                    "REQUEST_CONTACT" -> InlineButtonKind.RequestContact
                    "REQUEST_GEO_LOCATION" -> InlineButtonKind.RequestLocation
                    else -> InlineButtonKind.Callback
                },
                type = type,
                row = rowIndex,
                column = columnIndex,
                text = text,
                url = button.url?.takeIf { it.isNotEmpty() },
                payload = button.payload?.takeIf { it.isNotEmpty() },
                contactId = button.resolvedContactId?.takeIf { it > 0L },
                webApp = button.webApp?.takeIf { it.isNotEmpty() },
            )
        }
    }.filter { it.isNotEmpty() }
    if (rows.isEmpty()) return null
    return InlineKeyboard(attach.callbackId?.takeIf { it.isNotEmpty() }, rows)
}

/** The server sends `from`/`length`; a range it does not name a type for is plain text. */
fun parseFormats(elements: List<MessageElementPayload>): List<FormatRange> =
    elements.mapNotNull { element ->
        val format = TextFormat.fromWireName(element.type) ?: return@mapNotNull null
        val length = element.resolvedLength
        if (length <= 0) return@mapNotNull null
        FormatRange(
            format = format,
            start = element.resolvedFrom,
            length = length,
            entityId = element.resolvedEntityId,
            entityName = element.entityName?.takeIf { it.isNotEmpty() },
            url = (if (format == TextFormat.Animoji) element.resolvedAnimojiUrl else element.resolvedUrl)
                ?.takeIf { it.isNotEmpty() },
        )
    }

/** The wire form of what the composer put on the text. */
fun formatElements(ranges: List<FormatRange>): List<MessageElementPayload> =
    ranges.filter { it.length > 0 }.map { range ->
        MessageElementPayload(
            type = range.format.wireName,
            from = JsonPrimitive(range.start),
            length = JsonPrimitive(range.length),
            entityId = range.entityId?.let(::JsonPrimitive),
            attributes = range.url?.takeIf { range.format == TextFormat.Animoji }?.let { url ->
                JsonObject(mapOf("animojiLottieUrl" to JsonPrimitive(url)))
            },
        )
    }

/** A channel forward names the channel on the link; a person's name is resolved from contacts. */
private fun parseForwarded(link: MessageLinkPayload): ForwardedFrom {
    val inner = link.message
    val isChannel = inner?.type.equals("CHANNEL", ignoreCase = true)
    return ForwardedFrom(
        senderId = inner?.resolvedSender ?: 0L,
        name = if (isChannel) link.chatName?.trim()?.ifEmpty { null } else null,
        avatarUrl = if (isChannel) link.chatIconUrl?.trim()?.ifEmpty { null } else null,
        isChannel = isChannel,
        chatId = link.resolvedChatId,
        messageId = inner?.resolvedId,
        time = inner?.resolvedTime ?: 0L,
    )
}

private fun parseCall(attach: ContentAttachmentPayload) = CallAttach(
    isVideo = attach.callType.equals("VIDEO", ignoreCase = true),
    isGroup = attach.hasJoinLink,
    missed = attach.resolvedDuration == 0L || attach.hangupType in FAILED_HANGUPS,
    durationMs = attach.resolvedDuration,
)

private val FAILED_HANGUPS = setOf("CANCELED", "REJECTED", "MISSED")

private fun parseLinkPreview(attach: ContentAttachmentPayload): LinkPreview? {
    val url = attach.url?.takeIf { it.isNotEmpty() } ?: return null
    return LinkPreview(
        url = MessageLinks.target(url),
        title = attach.title?.takeIf { it.isNotEmpty() },
        description = attach.description?.takeIf { it.isNotEmpty() },
        host = attach.host?.takeIf { it.isNotEmpty() } ?: MessageLinks.hostOf(url),
        imageUrl = attach.image?.baseUrl?.takeIf { it.isNotEmpty() },
    )
}

internal fun parseMedia(attaches: List<ContentAttachmentPayload>, commentPostId: Long? = null): List<MediaAttach> =
    attaches.mapNotNull { attach ->
        when (attach.type?.uppercase()) {
            "PHOTO" -> MediaAttach(
                kind = MediaKind.PHOTO,
                url = attach.baseUrl?.ifEmpty { null } ?: attach.url?.ifEmpty { null },
                previewBytes = previewBytes(attach),
                width = attach.resolvedWidth,
                height = attach.resolvedHeight,
                videoId = 0L,
                videoToken = null,
                thumbnailUrl = null,
                durationMs = 0L,
                isNote = false,
                identity = attach.resolvedPhotoId ?: attach.baseUrl?.ifEmpty { null },
                gifUrl = attach.mp4Url?.ifEmpty { null }?.takeIf { attach.resolvedGif },
            )
            "VIDEO" -> MediaAttach(
                kind = MediaKind.VIDEO,
                url = null,
                previewBytes = previewBytes(attach),
                width = attach.resolvedWidth,
                height = attach.resolvedHeight,
                videoId = attach.resolvedVideoId,
                videoToken = attach.token?.ifEmpty { null } ?: attach.videoToken?.ifEmpty { null },
                commentPostId = commentPostId,
                thumbnailUrl = attach.thumbnail?.ifEmpty { null } ?: attach.baseUrl?.ifEmpty { null },
                durationMs = attach.resolvedDuration,
                isNote = attach.resolvedVideoType == 1,
                identity = attach.resolvedVideoIdentity ?: attach.baseUrl?.ifEmpty { null },
            )
            else -> null
        }
    }

internal fun previewBytes(attach: ContentAttachmentPayload): ByteArray? {
    attach.previewByteValues()?.let { values ->
        return ByteArray(values.size) { index -> values[index].toByte() }
    }
    return attach.previewBase64Value()?.let { encoded ->
        val base64 = encoded.substringAfter("base64,", encoded)
        runCatching { android.util.Base64.decode(base64, android.util.Base64.DEFAULT) }.getOrNull()
    }
}

private fun parseReply(link: MessageLinkPayload): ReplyPreview? {
    val inner = link.message
    if (inner != null) {
        val id = inner.resolvedId ?: link.resolvedMessageId ?: return null
        val text = inner.text.orEmpty()
        return ReplyPreview(
            messageId = id,
            senderId = inner.resolvedSender,
            text = text,
            formats = parseFormats(inner.elements),
            time = inner.resolvedTime,
            preview = if (text.isEmpty()) {
                attachPreview(inner.attaches) ?: MessagePreview.Empty
            } else {
                MessagePreview.Empty
            },
        )
    }
    val id = link.resolvedMessageId ?: return null
    return ReplyPreview(messageId = id, senderId = 0L, text = "")
}

private fun parseControl(control: ContentAttachmentPayload, senderId: Long): ControlMessage {
    val kind = when (control.event) {
        "system" -> ControlKind.System
        "new" -> ControlKind.Created
        "add" -> ControlKind.Added
        "remove" -> ControlKind.Removed
        "title" -> ControlKind.Renamed
        "icon" -> ControlKind.PhotoChanged
        "leave" -> ControlKind.Left
        "joinByLink" -> ControlKind.JoinedByLink
        "pin" -> ControlKind.Pinned
        else -> ControlKind.Other
    }
    return ControlMessage(
        kind = kind,
        senderId = senderId,
        userIds = control.resolvedUserIds(),
        title = control.title?.takeIf { it.isNotEmpty() },
    )
}

private fun attachPreview(attaches: List<ContentAttachmentPayload>): MessagePreview? =
    ChatListParser.attachmentsPreview(attaches)
