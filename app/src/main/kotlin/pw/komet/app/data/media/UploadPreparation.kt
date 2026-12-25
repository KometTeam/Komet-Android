package pw.komet.app.data.media

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Why an attachment did not make it onto the wire. */
sealed class MediaException(message: String) : Exception(message) {
    data object Unreadable : MediaException("the picked file cannot be read")
}

/**
 * The file to put on the CDN. [temporary] marks one made for this attempt alone: the staged
 * original has to survive a failure, because a retry has nothing else to send.
 */
data class PreparedUpload(val file: File, val temporary: Boolean)

/** Turns the picked file into the one the CDN should get. */
fun interface UploadPreparation {
    suspend fun prepare(attachment: PendingAttachment): PreparedUpload
}

/**
 * A photo is re-encoded into a file of its own; a video, a file or a recording goes up
 * exactly as it was staged, so the staged copy is handed over untouched and must outlive a
 * failed attempt.
 */
class CacheUploadPreparation(private val context: Context) : UploadPreparation {
    override suspend fun prepare(attachment: PendingAttachment): PreparedUpload =
        withContext(Dispatchers.IO) {
            val source = Uri.parse(attachment.uri)
            when (attachment.kind) {
                PendingAttachmentKind.PHOTO -> {
                    val directory = File(context.cacheDir, DIRECTORY).apply { mkdirs() }
                    val target = File(directory, "${System.nanoTime()}.jpg")
                    PreparedUpload(PhotoOptimizer.prepare(context, source, target), temporary = true)
                }
                PendingAttachmentKind.VIDEO,
                PendingAttachmentKind.FILE,
                PendingAttachmentKind.VOICE,
                PendingAttachmentKind.STICKER,
                PendingAttachmentKind.POLL,
                PendingAttachmentKind.LOCATION,
                PendingAttachmentKind.CONTACT,
                PendingAttachmentKind.STORY_REPLY,
                PendingAttachmentKind.VIDEO_NOTE,
                -> {
                    val path = source.path ?: throw MediaException.Unreadable
                    PreparedUpload(File(path), temporary = false)
                }
            }
        }

    private companion object {
        const val DIRECTORY = "uploads"
    }
}
