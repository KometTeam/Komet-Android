package pw.komet.app.data.media

import kotlinx.serialization.Serializable
import pw.komet.app.backend.protocol.ProtocolJson

enum class PendingAttachmentKind {
    PHOTO, VIDEO, FILE, VOICE, VIDEO_NOTE, STICKER, POLL, LOCATION, CONTACT, STORY_REPLY;

    /** Named in the send and never uploaded: the server already has it, or it is a few values. */
    val isNamed: Boolean get() = this == STICKER || this == POLL || this == LOCATION || this == CONTACT || this == STORY_REPLY
}

/**
 * A file the user picked, on its way to a chat. It is stored beside the queued message
 * rather than uploaded on the spot, so a send interrupted by a lost connection or a killed
 * process resumes from what the picker handed over.
 *
 * [uri] points into the app's own cache, never at the picker's address: the latter is only
 * good while the process lives, and a queued send outlives it.
 *
 * A video carries [thumbnailUri] and [durationMs] because its bubble has to show something
 * before a byte of it has been uploaded, and the frame cannot be pulled out of the file on
 * the drawing thread. A voice carries its [durationMs] and the 80 bars of its [wave] for the
 * same reason, and because both travel in the send itself — the server measures neither.
 *
 * A STICKER is no file: [uri] is its picture and [stickerId] what the send names, so it waits
 * in the queue like anything else and is drawn while it does. A POLL, a LOCATION and a CONTACT
 * are no files either: the poll's question, answers and settings, the point, or the person's id
 * (with [name] and [uri] as the name and picture the card is drawn with) travel as they are.
 * A STORY_REPLY names the story answered: [storyId], its owner in [contactId] and [storyOwnerType].
 */
@Serializable
data class PendingAttachment(
    val kind: PendingAttachmentKind,
    val uri: String,
    val name: String,
    val size: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val thumbnailUri: String? = null,
    val durationMs: Long = 0L,
    val wave: List<Int> = emptyList(),
    val stickerId: Long = 0L,
    val lottieUrl: String? = null,
    val pollAnswers: List<String> = emptyList(),
    val pollSettings: Int = 0,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val zoom: Double = 0.0,
    val contactId: Long = 0L,
    val storyId: Long = 0L,
    val storyOwnerType: Int = 0,
)

internal fun encodeAttachments(attachments: List<PendingAttachment>): String? =
    if (attachments.isEmpty()) null else ProtocolJson.encodeToString(attachments)

internal fun decodeAttachments(stored: String?): List<PendingAttachment> {
    if (stored.isNullOrEmpty()) return emptyList()
    return runCatching {
        ProtocolJson.decodeFromString<List<PendingAttachment>>(stored)
    }.getOrDefault(emptyList())
}
