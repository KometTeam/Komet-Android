package pw.komet.app.data.media.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/** What a video is before it is edited: its size as SEEN (rotation applied), length and rate. */
data class VideoInfo(
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val fps: Float,
    val hasAudio: Boolean,
)

/**
 * Reads a picked video, a port of the original's native `probe` and `frames`: the size and
 * length from the metadata, the frame rate and the audio track from the container, and
 * scaled frames for the trimmer's strip.
 */
object VideoProbe {
    suspend fun info(context: Context, source: Uri): VideoInfo? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, source)
            val rotation = retriever.number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            val rawWidth = retriever.number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            val rawHeight = retriever.number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            if (rawWidth <= 0 || rawHeight <= 0) return@withContext null
            val turned = rotation % 180L != 0L
            val (fps, hasAudio) = tracks(context, source)
            VideoInfo(
                width = if (turned) rawHeight else rawWidth,
                height = if (turned) rawWidth else rawHeight,
                durationMs = retriever.number(MediaMetadataRetriever.METADATA_KEY_DURATION),
                fps = fps,
                hasAudio = hasAudio,
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Frames at the given times, each at most [size] on its long side. [precise] asks for the
     * exact frame rather than the nearest key frame — slower, and only worth it for a still
     * that is edited on.
     */
    suspend fun frames(
        context: Context,
        source: Uri,
        timesMs: List<Long>,
        size: Int,
        precise: Boolean = false,
    ): List<Bitmap?> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, source)
            timesMs.map { frameAt(retriever, it, size, precise) }
        } catch (_: Exception) {
            timesMs.map { null }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun frameAt(retriever: MediaMetadataRetriever, timeMs: Long, size: Int, precise: Boolean): Bitmap? {
        val option = if (precise) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        val micros = timeMs * 1000L
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(micros, option, size, size)
            } else {
                retriever.getFrameAtTime(micros, option)?.let { scaledDown(it, size) }
            }
        }.getOrNull()
    }

    private fun scaledDown(frame: Bitmap, size: Int): Bitmap {
        val longest = max(frame.width, frame.height)
        if (longest <= size) return frame
        val scale = size.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            frame,
            (frame.width * scale).roundToInt().coerceAtLeast(1),
            (frame.height * scale).roundToInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== frame) frame.recycle()
        return scaled
    }

    /** The frame rate and whether there is sound; an unreadable container reads as 30 fps and silent. */
    private fun tracks(context: Context, source: Uri): Pair<Float, Boolean> {
        val extractor = MediaExtractor()
        val formats = runCatching {
            extractor.setDataSource(context, source, null)
            (0 until extractor.trackCount).map(extractor::getTrackFormat)
        }.getOrDefault(emptyList())
        extractor.release()
        val hasAudio = formats.any { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        val fps = formats
            .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            ?.takeIf { it.containsKey(MediaFormat.KEY_FRAME_RATE) }
            ?.let { format ->
                runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                    .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
            }
        return (fps?.takeIf { it > 0f } ?: DEFAULT_FPS) to hasAudio
    }

    private fun MediaMetadataRetriever.number(key: Int): Long =
        extractMetadata(key)?.toLongOrNull() ?: 0L

    private const val DEFAULT_FPS = 30f
}
