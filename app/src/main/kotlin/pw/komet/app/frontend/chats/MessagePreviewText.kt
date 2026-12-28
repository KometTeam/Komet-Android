package pw.komet.app.frontend.chats

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import pw.komet.app.R
import pw.komet.app.data.chats.AttachmentPreview
import pw.komet.app.data.chats.CallPreview
import pw.komet.app.data.chats.ControlEvent
import pw.komet.app.data.chats.MessagePreview

@Composable
fun MessagePreview.label(): String = label(LocalContext.current.resources)

/** The same words outside composition — a system notification has no composition to ask. */
fun MessagePreview.label(resources: Resources): String = when (this) {
    MessagePreview.Empty -> ""
    is MessagePreview.Text -> text
    MessagePreview.Unreadable -> resources.getString(R.string.chat_encryption_wrong_key)
    is MessagePreview.Attachment -> {
        val label = resources.attachmentLabel(kind, detail)
        if (caption.isNullOrEmpty()) label else "$label: $caption"
    }
    is MessagePreview.Control -> when {
        event == ControlEvent.TitleChanged && text != null -> resources.getString(R.string.preview_control_title_changed_to, text)
        event == ControlEvent.IconChanged -> resources.getString(controlResource(event))
        else -> text ?: resources.getString(controlResource(event))
    }
    is MessagePreview.Call -> resources.getString(callResource(kind))
    is MessagePreview.Forwarded -> {
        val inner = inner.label(resources)
        val fallback = resources.getString(R.string.preview_forwarded)
        "↪ " + inner.ifEmpty { fallback }
    }
}

private fun Resources.attachmentLabel(kind: AttachmentPreview, detail: String?): String = when (kind) {
    AttachmentPreview.Photo -> getString(R.string.scheduled_attach_photo)
    AttachmentPreview.Video -> getString(R.string.scheduled_attach_video)
    AttachmentPreview.VideoNote -> getString(R.string.preview_video_note)
    AttachmentPreview.Voice -> getString(R.string.upload_notification_voice)
    AttachmentPreview.File -> detail?.let { getString(R.string.preview_attachment_file, it) }
        ?: getString(R.string.scheduled_attach_file)
    AttachmentPreview.Sticker -> getString(R.string.preview_sticker)
    AttachmentPreview.Link -> detail?.let { getString(R.string.preview_attachment_link, it) }
        ?: getString(R.string.contact_profile_info_link)
    AttachmentPreview.Poll -> detail?.let { getString(R.string.preview_attachment_poll, it) }
        ?: getString(R.string.attach_sheet_poll)
    AttachmentPreview.Location -> getString(R.string.scheduled_attach_location)
    AttachmentPreview.Contact -> getString(R.string.nfc_peer_first_name_fallback)
    AttachmentPreview.Unknown -> getString(R.string.scheduled_attach_generic)
}

private fun controlResource(event: ControlEvent): Int = when (event) {
    ControlEvent.Created -> R.string.preview_control_created
    ControlEvent.Joined -> R.string.preview_control_joined
    ControlEvent.Left -> R.string.preview_control_left
    ControlEvent.Removed -> R.string.preview_control_removed
    ControlEvent.Pinned -> R.string.preview_control_pinned
    ControlEvent.TitleChanged -> R.string.preview_control_title_changed
    ControlEvent.IconChanged -> R.string.preview_control_icon_changed
    ControlEvent.Unknown -> R.string.preview_control_generic
}

private fun callResource(kind: CallPreview): Int = when (kind) {
    CallPreview.GroupVoice -> R.string.preview_call_group_voice
    CallPreview.GroupVideo -> R.string.preview_call_group_video
    CallPreview.MissedVoice -> R.string.preview_call_missed_voice
    CallPreview.MissedVideo -> R.string.preview_call_missed_video
    CallPreview.Voice -> R.string.preview_call_voice
    CallPreview.Video -> R.string.preview_call_video
}
