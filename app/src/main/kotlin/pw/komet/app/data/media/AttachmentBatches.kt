package pw.komet.app.data.media

/** One outgoing message: what it carries and the text under it. */
data class AttachmentBatch(val caption: String, val attachments: List<PendingAttachment>)

/**
 * How one pick becomes messages, exactly as the original's `sendPhotos` splits it: every
 * video is a message of its own and goes first, all photos go together as one album, and a
 * file is always alone. The caption belongs to the album; only when there is no album does
 * it fall to the first message instead, so it is sent once and never repeated.
 */
object AttachmentBatches {
    fun split(attachments: List<PendingAttachment>, caption: String): List<AttachmentBatch> {
        val photos = attachments.filter { it.kind == PendingAttachmentKind.PHOTO }
        val batches = buildList {
            attachments.filter { it.kind == PendingAttachmentKind.VIDEO }
                .forEach { add(AttachmentBatch("", listOf(it))) }
            if (photos.isNotEmpty()) add(AttachmentBatch(caption, photos))
            attachments.filter { it.kind == PendingAttachmentKind.FILE }
                .forEach { add(AttachmentBatch("", listOf(it))) }
        }
        if (photos.isNotEmpty() || batches.isEmpty()) return batches
        return listOf(batches.first().copy(caption = caption)) + batches.drop(1)
    }
}
