package pw.komet.app.frontend.chats

import pw.komet.app.core.database.DraftEntity
import pw.komet.app.core.database.OutboxEntity
import pw.komet.app.data.chats.AttachmentPreview
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.data.chats.MessagePreview
import pw.komet.app.data.chats.OwnStatus
import pw.komet.app.data.crypto.Decryption
import pw.komet.app.data.crypto.EncryptedPhotos
import pw.komet.app.data.media.PendingAttachmentKind
import pw.komet.app.data.media.decodeAttachments

internal data class ChatListRows(
    val main: List<ChatPreview> = emptyList(),
    val archive: List<ChatPreview> = emptyList(),
    val pending: Map<Long, OutboxEntity> = emptyMap(),
) {
    fun handoff(previous: ChatListRows, answeredAt: (Long) -> Long?): ChatListRows {
        if (previous.pending.isEmpty()) return this
        val held = previous.pending.filter { (id, entry) ->
            val next = pending[id]
            if (next != null && next.atLeastAsNewAs(entry)) return@filter false
            val confirmed = answeredAt(entry.cid) ?: return@filter false
            val row = main.firstOrNull { it.id == id } ?: archive.firstOrNull { it.id == id }
            row != null && row.lastMessageTime < confirmed
        }
        return if (held.isEmpty()) this else copy(pending = pending + held)
    }
}

private fun OutboxEntity.atLeastAsNewAs(other: OutboxEntity) =
    createdAt > other.createdAt || (createdAt == other.createdAt && cid <= other.cid)

internal fun foldChatList(
    chats: List<ChatPreview>,
    pending: Map<Long, OutboxEntity>,
    drafts: Map<Long, DraftEntity>,
    encrypted: Set<Long>,
): List<ChatPreview> {
    if (pending.isEmpty() && drafts.isEmpty()) return chats
    var reorder = false
    val rows = chats.map { chat ->
        val entry = pending[chat.id]?.takeIf { it.createdAt > chat.lastMessageTime }
        val time = entry?.createdAt ?: chat.lastMessageTime
        val draft = drafts[chat.id]?.takeIf { it.updatedAt > time }?.text
        when {
            entry != null -> {
                if (!chat.isPinned) reorder = true
                chat.copy(
                    preview = entry.preview(chat.id in encrypted),
                    senderName = null,
                    lastMessageTime = time,
                    lastEventTime = time,
                    ownStatus = if (entry.failed) OwnStatus.ERROR else OwnStatus.SENDING,
                    draft = draft,
                )
            }
            chat.draft != draft -> chat.copy(draft = draft)
            else -> chat
        }
    }
    return if (reorder) rows.sortedByDescending { if (it.isPinned) Long.MAX_VALUE else it.lastEventTime } else rows
}

private fun OutboxEntity.preview(encrypted: Boolean): MessagePreview {
    val attachment = decodeAttachments(attachments).firstOrNull()
    val caption = text.takeIf { it.isNotBlank() }
    val kind = when (attachment?.kind) {
        null, PendingAttachmentKind.STORY_REPLY -> return caption?.let(MessagePreview::Text) ?: MessagePreview.Empty
        PendingAttachmentKind.PHOTO -> AttachmentPreview.Photo
        PendingAttachmentKind.VIDEO -> AttachmentPreview.Video
        PendingAttachmentKind.VIDEO_NOTE -> AttachmentPreview.VideoNote
        PendingAttachmentKind.VOICE -> AttachmentPreview.Voice
        PendingAttachmentKind.STICKER -> AttachmentPreview.Sticker
        PendingAttachmentKind.LOCATION -> AttachmentPreview.Location
        PendingAttachmentKind.CONTACT -> AttachmentPreview.Contact
        PendingAttachmentKind.POLL -> return MessagePreview.Attachment(AttachmentPreview.Poll, attachment.name)
        PendingAttachmentKind.FILE -> when {
            encrypted && EncryptedPhotos.holdsImage(attachment.name) -> AttachmentPreview.Photo
            caption == null -> return MessagePreview.Attachment(AttachmentPreview.File, attachment.name.ifBlank { null })
            else -> AttachmentPreview.File
        }
    }
    return MessagePreview.Attachment(kind, caption = caption)
}

internal suspend fun MessagePreview.readable(decrypt: suspend (String) -> Decryption): MessagePreview {
    val text = when (this) {
        is MessagePreview.Text -> text
        is MessagePreview.Attachment -> caption ?: return this
        else -> return this
    }
    return when (val result = decrypt(text)) {
        is Decryption.Text -> if (this is MessagePreview.Attachment) copy(caption = result.value) else MessagePreview.Text(result.value)
        Decryption.WrongKey -> MessagePreview.Unreadable
        is Decryption.Ticket -> MessagePreview.Attachment(AttachmentPreview.Photo)
        Decryption.Plain -> this
    }
}
