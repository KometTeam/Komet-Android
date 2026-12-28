package pw.komet.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import pw.komet.app.core.push.LaunchRequests
import java.io.File

data class CommentMedia(
    val uri: String,
    val kind: Kind,
    val name: String,
    internal val gallery: GalleryItem? = null,
    val size: Long = 0L,
) {
    enum class Kind { Photo, Video, File }

    companion object {
        const val MAX_ITEMS = 10
    }
}

/**
 * Where a picked file waits for its turn.
 *
 * The photo picker's address is only good while the process lives, and a queued send has to
 * survive longer than that, so the bytes are copied into the cache at the tap and the queue
 * stores that path instead. It is a plain copy — the re-encoding happens on the attempt,
 * where a failure can still be retried.
 */
object PickedMediaStore {
    private const val DIRECTORY = "outbox-media"
    private const val THUMBNAIL_SIZE = 512

    suspend fun commentDocument(context: Context, source: Uri): CommentMedia =
        withContext(Dispatchers.IO) {
            if (!LaunchRequests.isForeignContent(source)) throw MediaException.Unreadable
            val name = queryName(context, source)?.let(::commentFileName) ?: "file"
            CommentMedia(source.toString(), CommentMedia.Kind.File, name, size = sizeOf(context, source))
        }

    fun commentGallery(item: GalleryItem, asFile: Boolean): CommentMedia {
        val kind = when {
            asFile -> CommentMedia.Kind.File
            item.isVideo -> CommentMedia.Kind.Video
            else -> CommentMedia.Kind.Photo
        }
        return CommentMedia(item.uri.toString(), kind, if (item.isVideo) FALLBACK_VIDEO else FALLBACK_PHOTO, item)
    }

    fun releaseCommentMedia(items: List<CommentMedia>) {
        items.forEach { media ->
            media.gallery?.uri?.takeIf { it.scheme == "file" }?.let(::discard)
        }
    }

    internal fun commentFileName(name: String): String? =
        name.substringAfterLast('/').substringAfterLast('\\').filterNot(Char::isISOControl).trim()
            .takeIf { it.isNotBlank() && it != "." && it != ".." && it.toByteArray().size <= 255 }

    internal suspend fun <T> withCommentUpload(
        context: Context,
        media: List<CommentMedia>,
        send: suspend (List<Pair<CommentMedia.Kind, String>>) -> T,
    ): T =
        withContext(Dispatchers.IO) {
            require(media.size in 1..CommentMedia.MAX_ITEMS)
            val directory = File(context.cacheDir, "$UPLOADS_DIRECTORY/comment_${System.nanoTime()}")
            if (!directory.mkdirs()) throw MediaException.Unreadable
            try {
                val paths = media.mapIndexed { index, item ->
                    currentCoroutineContext().ensureActive()
                    val slot = File(directory, index.toString())
                    if (!slot.mkdir()) throw MediaException.Unreadable
                    item.kind to prepareCommentMedia(context, item, slot).absolutePath
                }
                send(paths)
            } finally {
                directory.deleteRecursively()
            }
        }

    private suspend fun prepareCommentMedia(context: Context, media: CommentMedia, directory: File): File {
        val source = Uri.parse(media.uri)
        val gallery = media.gallery
        if (!LaunchRequests.isForeignContent(source)) {
            val local = adopted(source)?.canonicalFile
            if (gallery?.uri != source || local?.parentFile != File(context.cacheDir, DIRECTORY).canonicalFile) {
                throw MediaException.Unreadable
            }
        }
        if (media.kind == CommentMedia.Kind.Photo) {
            return PhotoOptimizer.prepare(context, source, File(directory, FALLBACK_PHOTO))
        }
        val name = if (gallery != null && media.kind == CommentMedia.Kind.File) {
            val displayName = queryName(context, gallery.editedFrom ?: source)
            fileNameFor(displayName, gallery.editedFrom != null, gallery.isVideo)
        } else {
            media.name
        }
        val file = File(directory, commentFileName(name) ?: throw MediaException.Unreadable)
        val input = context.contentResolver.openInputStream(source) ?: throw MediaException.Unreadable
        input.use { stream ->
            file.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = stream.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
        }
        if (file.length() == 0L) throw MediaException.Unreadable
        return file
    }

    /** A draft owns its own copy, so it survives a temporary picker permission ending. */
    suspend fun copyStorySource(context: Context, source: Uri): Pair<Uri, Boolean>? = withContext(Dispatchers.IO) {
        val isVideo = context.contentResolver.getType(source)?.startsWith("video/") == true
        copyIntoCache(context, source)?.let { Uri.fromFile(it) to isVideo }
    }

    /**
     * [video] is what the gallery said the pick is; a file the app wrote itself has no type a
     * resolver could report, and an exported video would otherwise be staged as a photo.
     */
    suspend fun stage(context: Context, source: Uri, video: Boolean? = null): PendingAttachment? =
        withContext(Dispatchers.IO) {
            val kind = when (video) {
                true -> PendingAttachmentKind.VIDEO
                false -> PendingAttachmentKind.PHOTO
                null -> kindOf(context, source)
            }
            val target = adopted(source) ?: copyIntoCache(context, source) ?: return@withContext null
            val staged = PendingAttachment(
                kind = kind,
                uri = Uri.fromFile(target).toString(),
                name = displayName(context, source, kind),
                size = target.length(),
            )
            when (kind) {
                PendingAttachmentKind.PHOTO -> staged.withImageBounds(target)
                PendingAttachmentKind.VIDEO -> staged.withVideoPreview(context, target)
                PendingAttachmentKind.FILE,
                PendingAttachmentKind.VOICE,
                PendingAttachmentKind.VIDEO_NOTE,
                PendingAttachmentKind.STICKER,
                PendingAttachmentKind.POLL,
                PendingAttachmentKind.LOCATION,
                PendingAttachmentKind.CONTACT,
                PendingAttachmentKind.STORY_REPLY,
                -> staged
            }
        }

    /**
     * A gallery pick sent as a document: the bytes as they are, never re-encoded, under the
     * name the gallery shows. An edit is a JPEG whatever the photo was, so its name says so;
     * a shot or an edit already waits here and is taken over rather than copied.
     */
    suspend fun stageAsFile(context: Context, pick: GalleryItem): PendingAttachment? =
        withContext(Dispatchers.IO) {
            val target = adopted(pick.uri) ?: copyIntoCache(context, pick.uri) ?: return@withContext null
            PendingAttachment(
                kind = PendingAttachmentKind.FILE,
                uri = Uri.fromFile(target).toString(),
                name = fileNameFor(
                    displayName = queryName(context, pick.editedFrom ?: pick.uri),
                    edited = pick.editedFrom != null,
                    video = pick.isVideo,
                ),
                size = target.length(),
            )
        }

    internal fun fileNameFor(displayName: String?, edited: Boolean, video: Boolean): String {
        val name = displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: return if (video) FALLBACK_VIDEO else FALLBACK_PHOTO
        if (!edited) return name
        val stem = name.substringBeforeLast('.').ifEmpty { name }
        return if (video) "$stem.mp4" else "$stem.jpg"
    }

    /**
     * Where a recording is written: beside the staged picks, so the queue releases it
     * after the send exactly as it releases them.
     */
    fun newRecording(context: Context): File = newFile(context, "ogg")

    fun newVideoNote(context: Context): File = newFile(context, "mp4")

    /**
     * Where the camera app writes a shot: here too, so a sent shot is adopted as it is by
     * [stage] and one that is never sent is simply [discard]ed.
     */
    fun newShot(context: Context): File = newFile(context, "jpg")

    /** An edited copy waits here too, so an edit that is never sent dies with the sheet. */
    fun newEditedPhoto(context: Context): File = newFile(context, "jpg")

    fun newEditedVideo(context: Context): File = newFile(context, "mp4")

    /** How many bytes a pick holds, for the size a video preview reports before any edit. */
    suspend fun sizeOf(context: Context, source: Uri): Long = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openAssetFileDescriptor(source, "r")?.use { it.length }
        }.getOrNull()?.takeIf { it >= 0L } ?: 0L
    }

    /** The camera app runs in another process; it is granted this one file and nothing else. */
    fun writableUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    fun discard(uri: Uri) = deleteStaged(uri.toString())

    /**
     * A recorded note, ready for the queue: its first frame is written beside it for the
     * bubble to show while the upload runs. The length is the one the recording measured,
     * as the original sends it, not the one the file reports.
     */
    suspend fun stageVideoNote(context: Context, file: File, durationMs: Long): PendingAttachment =
        withContext(Dispatchers.IO) {
            PendingAttachment(
                kind = PendingAttachmentKind.VIDEO_NOTE,
                uri = Uri.fromFile(file).toString(),
                name = file.name,
                size = file.length(),
            ).withVideoPreview(context, file).copy(durationMs = durationMs)
        }

    private fun newFile(context: Context, extension: String): File {
        val directory = File(context.cacheDir, DIRECTORY).apply { mkdirs() }
        return File(directory, "${System.nanoTime()}.$extension")
    }

    /**
     * A document is sent as a FILE whatever it contains: a picture picked from the file tab
     * is meant to arrive as that exact file, not re-encoded into a photo.
     */
    suspend fun stageDocument(context: Context, source: Uri): PendingAttachment? =
        withContext(Dispatchers.IO) {
            val target = copyIntoCache(context, source) ?: return@withContext null
            PendingAttachment(
                kind = PendingAttachmentKind.FILE,
                uri = Uri.fromFile(target).toString(),
                name = displayName(context, source, PendingAttachmentKind.FILE),
                size = target.length(),
            )
        }

    /**
     * A staged photo sealed for an encrypted chat: [seal] turns its PNG into the noise PNG
     * written beside it, and the photo itself goes. It travels as a FILE named
     * `photo_<stamp>.png`, as the original's `sendEncryptedPhotos` names it.
     */
    suspend fun sealPhoto(
        context: Context,
        photo: PendingAttachment,
        extension: String = "png",
        seal: suspend (ByteArray) -> ByteArray?,
    ): PendingAttachment? {
        val png = runCatching { PhotoOptimizer.uprightPng(context, Uri.parse(photo.uri)) }.getOrNull() ?: return null
        val sealed = seal(png) ?: return null
        return withContext(Dispatchers.IO) {
            val target = newFile(context, extension)
            target.writeBytes(sealed)
            deleteStaged(photo.uri)
            photo.thumbnailUri?.let(::deleteStaged)
            PendingAttachment(
                kind = PendingAttachmentKind.FILE,
                uri = Uri.fromFile(target).toString(),
                name = "photo_${System.currentTimeMillis() * 1000}.$extension",
                size = target.length(),
            )
        }
    }

    /**
     * Staged copies, camera shots, edits and upload or export scratch files nothing will release:
     * the process died with the attach sheet open or mid-upload, or an account signed out with
     * sends queued. Files of [referenced] (what the outbox still holds) and anything touched in the
     * last [STALE_MILLIS] (a sheet that is open now) are kept. Settings → Storage never saw these.
     */
    fun sweep(context: Context, referenced: Set<String>) {
        val cutoff = System.currentTimeMillis() - STALE_MILLIS
        listOf(DIRECTORY, UPLOADS_DIRECTORY, EXPORT_DIRECTORY).forEach { name ->
            File(context.cacheDir, name).listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff && file.absolutePath !in referenced) file.delete()
                if (name == UPLOADS_DIRECTORY && file.isDirectory && file.name.startsWith("comment_") && file.lastModified() < cutoff) {
                    file.deleteRecursively()
                }
            }
        }
    }

    /** The files [attachments] point at, as [sweep] compares them. */
    fun pathsOf(attachments: List<PendingAttachment>): List<String> = attachments.flatMap { attachment ->
        listOfNotNull(attachment.uri, attachment.thumbnailUri).mapNotNull { Uri.parse(it).path?.let(::File)?.absolutePath }
    }

    private const val STALE_MILLIS = 6 * 60 * 60 * 1000L
    private const val EXPORT_DIRECTORY = "export"
    private const val UPLOADS_DIRECTORY = "uploads"

    /** Deletes what a finished or abandoned send staged; anything else is left alone. */
    fun release(attachments: List<PendingAttachment>) {
        attachments.forEach { attachment ->
            deleteStaged(attachment.uri)
            attachment.thumbnailUri?.let(::deleteStaged)
        }
    }

    private fun deleteStaged(uri: String) {
        val path = Uri.parse(uri).path ?: return
        val file = File(path)
        if (file.parentFile?.name == DIRECTORY) file.delete()
    }

    private fun kindOf(context: Context, source: Uri): PendingAttachmentKind {
        val type = context.contentResolver.getType(source).orEmpty()
        return if (type.startsWith("video/")) {
            PendingAttachmentKind.VIDEO
        } else {
            PendingAttachmentKind.PHOTO
        }
    }

    /** A file that already waits here — a camera shot — is taken over rather than copied. */
    private fun adopted(source: Uri): File? {
        if (source.scheme != "file") return null
        val file = File(source.path ?: return null)
        return file.takeIf { it.parentFile?.name == DIRECTORY && it.length() > 0 }
    }

    private fun copyIntoCache(context: Context, source: Uri): File? {
        val directory = File(context.cacheDir, DIRECTORY).apply { mkdirs() }
        val target = File(directory, "${System.nanoTime()}.bin")
        val copied = runCatching {
            context.contentResolver.openInputStream(source)?.use { input ->
                target.outputStream().use(input::copyTo)
            } != null
        }.getOrDefault(false)
        if (!copied || target.length() == 0L) {
            target.delete()
            return null
        }
        return target
    }

    /**
     * The size as it will be seen: a camera often stores the pixels sideways and says so in
     * EXIF, and the bubble of a sending photo would otherwise take the wrong shape until the
     * server answers with the re-encoded one.
     */
    private fun PendingAttachment.withImageBounds(file: File): PendingAttachment {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.path, bounds) }
        val degrees = runCatching { ExifInterface(file.path).rotationDegrees }.getOrDefault(0)
        val turned = degrees == 90 || degrees == 270
        val width = bounds.outWidth.coerceAtLeast(0)
        val height = bounds.outHeight.coerceAtLeast(0)
        return copy(
            width = if (turned) height else width,
            height = if (turned) width else height,
        )
    }

    /**
     * A frame is pulled once, here, and written beside the video: the bubble shows it while
     * the upload runs, and the drawing thread never opens the file.
     */
    private fun PendingAttachment.withVideoPreview(
        context: Context,
        file: File,
    ): PendingAttachment {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            val duration = retriever.metadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val rotation = retriever.metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            val rawWidth = retriever.metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            val rawHeight = retriever.metadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            val turned = rotation == 90L || rotation == 270L
            copy(
                width = if (turned) rawHeight else rawWidth,
                height = if (turned) rawWidth else rawHeight,
                durationMs = duration,
                thumbnailUri = writeThumbnail(context, retriever),
            )
        } catch (_: Exception) {
            this
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun writeThumbnail(context: Context, retriever: MediaMetadataRetriever): String? {
        val frame = runCatching { retriever.frameAtTime }.getOrNull() ?: return null
        return try {
            val scale = THUMBNAIL_SIZE.toFloat() / maxOf(frame.width, frame.height).coerceAtLeast(1)
            val scaled = if (scale >= 1f) {
                frame
            } else {
                Bitmap.createScaledBitmap(
                    frame,
                    (frame.width * scale).toInt().coerceAtLeast(1),
                    (frame.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            }
            val directory = File(context.cacheDir, DIRECTORY).apply { mkdirs() }
            val target = File(directory, "${System.nanoTime()}-thumb.jpg")
            target.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            if (scaled !== frame) scaled.recycle()
            Uri.fromFile(target).toString()
        } catch (_: Exception) {
            null
        } finally {
            frame.recycle()
        }
    }

    private fun MediaMetadataRetriever.metadata(key: Int): Long =
        extractMetadata(key)?.toLongOrNull() ?: 0L

    private fun displayName(
        context: Context,
        source: Uri,
        kind: PendingAttachmentKind,
    ): String =
        queryName(context, source)?.takeIf { it.isNotEmpty() } ?: when (kind) {
            PendingAttachmentKind.PHOTO -> FALLBACK_PHOTO
            PendingAttachmentKind.VIDEO -> FALLBACK_VIDEO
            PendingAttachmentKind.FILE -> "file"
            PendingAttachmentKind.VOICE -> "voice.ogg"
            PendingAttachmentKind.VIDEO_NOTE -> "note.mp4"
            PendingAttachmentKind.STICKER -> "sticker"
            PendingAttachmentKind.POLL -> "poll"
            PendingAttachmentKind.LOCATION -> "location"
            PendingAttachmentKind.CONTACT -> "contact"
            PendingAttachmentKind.STORY_REPLY -> "story"
        }

    private fun queryName(context: Context, source: Uri): String? = runCatching {
        context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    private const val FALLBACK_PHOTO = "photo.jpg"
    private const val FALLBACK_VIDEO = "video.mp4"
}
