package pw.komet.app.frontend.chats.chat.attach.video

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.video.VideoExportSpec
import pw.komet.app.data.media.video.VideoExporter
import pw.komet.app.data.media.video.VideoInfo
import pw.komet.app.data.media.video.VideoProbe
import pw.komet.app.data.media.video.VideoSize
import pw.komet.app.data.media.video.VideoSizing
import pw.komet.app.data.media.video.glColorMatrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** What the sheet needs from the device to turn an edit into a file; a seam for the tests. */
interface VideoTranscoding {
    suspend fun info(source: Uri): VideoInfo?

    suspend fun overlay(edit: VideoEdit, output: VideoSize): Bitmap?

    suspend fun export(source: Uri, target: File, spec: VideoExportSpec, onProgress: (Float) -> Unit): Boolean

    fun newTarget(): File
}

class DeviceVideoTranscoding(private val context: Context) : VideoTranscoding {
    private val exporter = VideoExporter(context)

    override suspend fun info(source: Uri): VideoInfo? = VideoProbe.info(context, source)

    override suspend fun overlay(edit: VideoEdit, output: VideoSize): Bitmap? =
        withContext(Dispatchers.Default) { VideoOverlay.bake(context, edit, output) }

    override suspend fun export(
        source: Uri,
        target: File,
        spec: VideoExportSpec,
        onProgress: (Float) -> Unit,
    ): Boolean = exporter.export(source, target, spec, onProgress)

    override fun newTarget(): File = PickedMediaStore.newEditedVideo(context)
}

/**
 * The video edits of one sheet, the original's `_videoEdits` with `_exportVideos`.
 *
 * An edit is kept per pick and only turned into a file when the pick is sent, one video after
 * another; a file whose edit has not changed since is reused, so a send that failed on the
 * second video does not export the first one again. Exports live beside the staged picks and
 * the ones that are not handed over are deleted with the sheet.
 */
@Stable
class SheetVideoEdits(private val transcoding: VideoTranscoding) {
    var edits by mutableStateOf<Map<Long, VideoEdit>>(emptyMap())
        private set

    private val exports = HashMap<Long, Exported>()

    private class Exported(val file: File, val signature: String)

    fun edit(item: GalleryItem): VideoEdit = edits[item.id] ?: VideoEdit()

    fun update(item: GalleryItem, edit: VideoEdit) {
        edits = edits + (item.id to edit)
    }

    /** What is sent for a pick: the export of an edited video, the pick itself otherwise. */
    fun sent(item: GalleryItem): GalleryItem {
        if (!item.isVideo || !edit(item).hasEdits) return item
        val exported = exports[item.id] ?: return item
        return item.copy(uri = Uri.fromFile(exported.file), editedFrom = item.uri)
    }

    /** False as soon as one video cannot be read or written; the ones before it are kept. */
    suspend fun exportAll(picks: List<GalleryItem>, onProgress: (Float) -> Unit): Boolean {
        for (item in picks) {
            if (!item.isVideo) continue
            val edit = edits[item.id]?.takeIf { it.hasEdits } ?: continue
            val info = transcoding.info(item.uri) ?: return false
            val geometry = edit.geometry(info.width.toFloat(), info.height.toFloat())
            val output = geometry.outputSize(edit.maxShortSide)
            val signature = edit.signature(output)
            if (exports[item.id]?.signature == signature) continue
            onProgress(0f)
            val target = transcoding.newTarget()
            val overlay = transcoding.overlay(edit, output)
            val spec = VideoExportSpec(
                startMs = edit.startMs,
                endMs = edit.endMs.takeIf { it > 0L },
                removeAudio = edit.muted,
                output = output,
                bitrate = VideoSizing.bitrate(output, info.fps),
                rotationDegrees = geometry.rotationDegrees,
                flipH = geometry.flipH,
                deviceCrop = geometry.deviceCrop()?.toList(),
                colorMatrix = glColorMatrix(if (edit.adjust.colorPristine) null else edit.adjust.matrix())?.toList(),
                overlay = overlay,
            )
            val written = try {
                transcoding.export(item.uri, target, spec, onProgress)
            } finally {
                overlay?.recycle()
            }
            if (!written) {
                target.delete()
                return false
            }
            exports.put(item.id, Exported(target, signature))?.file?.delete()
        }
        return true
    }

    fun close(handedOver: Set<Long>) {
        exports.forEach { (id, exported) ->
            val sent = id in handedOver && edits[id]?.hasEdits == true
            if (!sent) exported.file.delete()
        }
        exports.clear()
    }
}
