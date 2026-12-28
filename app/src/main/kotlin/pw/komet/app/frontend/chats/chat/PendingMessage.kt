package pw.komet.app.frontend.chats.chat

import pw.komet.app.data.chats.Poll
import pw.komet.app.data.chats.PollAnswer
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PendingAttachmentKind
import pw.komet.app.data.stickers.Sticker

internal fun pendingCid(message: ChatMessage): Long? = message.id
    .takeIf { it.startsWith(ChatController.PENDING_PREFIX) }
    ?.removePrefix(ChatController.PENDING_PREFIX)
    ?.toLongOrNull()

internal fun pendingSticker(sticker: Sticker) = PendingAttachment(
    kind = PendingAttachmentKind.STICKER,
    uri = sticker.url,
    name = sticker.id.toString(),
    width = sticker.width ?: 0,
    height = sticker.height ?: 0,
    stickerId = sticker.id,
    lottieUrl = sticker.lottieUrl,
)

internal fun pendingPick(pick: CommentMedia) = PendingAttachment(
    kind = when (pick.kind) {
        CommentMedia.Kind.Photo -> PendingAttachmentKind.PHOTO
        CommentMedia.Kind.Video -> PendingAttachmentKind.VIDEO
        CommentMedia.Kind.File -> PendingAttachmentKind.FILE
    },
    uri = pick.uri,
    name = pick.name,
    size = pick.size,
    width = pick.gallery?.width ?: 0,
    height = pick.gallery?.height ?: 0,
    durationMs = pick.gallery?.durationMs ?: 0L,
)

internal fun pendingChatMessage(
    cid: Long,
    senderId: Long,
    text: String,
    time: Long,
    attachments: List<PendingAttachment>,
    failed: Boolean = false,
    asChannel: Boolean = false,
    commentPostId: Long? = null,
) = ChatMessage(
    id = "${ChatController.PENDING_PREFIX}$cid",
    senderId = senderId,
    text = text,
    time = time,
    status = if (failed) "error" else "sending",
    asChannel = asChannel,
    attachPreview = null,
    control = null,
    reply = null,
    forwarded = null,
    media = attachments.mapNotNull(::pendingMedia),
    file = attachments.firstOrNull { it.kind == PendingAttachmentKind.FILE }
        ?.let { FileAttach(fileId = 0L, name = it.name, size = it.size, commentPostId = commentPostId) },
    voice = attachments.firstOrNull { it.kind == PendingAttachmentKind.VOICE }
        ?.let { VoiceAttach(audioId = 0L, url = null, durationMs = it.durationMs, wave = it.wave) },
    sticker = attachments.firstOrNull { it.kind == PendingAttachmentKind.STICKER }
        ?.let { StickerAttach(url = it.uri, lottieUrl = it.lottieUrl, stickerId = it.stickerId.toString()) },
    poll = attachments.firstOrNull { it.kind == PendingAttachmentKind.POLL }?.let { attachment ->
        PollAttach(
            pollId = 0L,
            title = attachment.name,
            draft = Poll(
                pollId = 0L,
                title = attachment.name,
                settings = attachment.pollSettings,
                answers = attachment.pollAnswers.mapIndexed { index, answer -> PollAnswer(index.toLong(), answer) },
            ),
        )
    },
    contact = attachments.firstOrNull { it.kind == PendingAttachmentKind.CONTACT }?.let {
        ContactCardAttach(
            contactId = it.contactId,
            firstName = null,
            lastName = null,
            name = it.name,
            phone = null,
            photoUrl = it.uri.ifEmpty { null },
        )
    },
    location = attachments.firstOrNull { it.kind == PendingAttachmentKind.LOCATION }
        ?.let { LocationAttach(it.latitude, it.longitude, it.zoom, title = null, address = null) },
)

private fun pendingMedia(attachment: PendingAttachment): MediaAttach? {
    val kind = when (attachment.kind) {
        PendingAttachmentKind.PHOTO -> MediaKind.PHOTO
        PendingAttachmentKind.VIDEO, PendingAttachmentKind.VIDEO_NOTE -> MediaKind.VIDEO
        else -> return null
    }
    return MediaAttach(
        kind = kind,
        url = attachment.uri.takeIf { kind == MediaKind.PHOTO || attachment.thumbnailUri == null },
        previewBytes = null,
        width = attachment.width,
        height = attachment.height,
        videoId = 0L,
        videoToken = null,
        thumbnailUrl = attachment.thumbnailUri,
        durationMs = attachment.durationMs,
        isNote = attachment.kind == PendingAttachmentKind.VIDEO_NOTE,
    )
}
