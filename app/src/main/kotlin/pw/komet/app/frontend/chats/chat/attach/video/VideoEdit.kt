package pw.komet.app.frontend.chats.chat.attach.video

import androidx.compose.ui.geometry.Size
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.video.VideoCrop
import pw.komet.app.data.media.video.VideoGeometry
import pw.komet.app.data.media.video.VideoSize
import pw.komet.app.frontend.chats.chat.attach.edit.EditMark

/**
 * What the video preview has changed about one picked video, the original's `VideoEditState`.
 *
 * It is a set of instructions, never a file: the video is played from its source with the
 * edit laid over it, and only the send turns it into a new file, once, which [signature] lets
 * the sheet reuse while nothing has changed since. [marksCanvas] is the dp box the marks were
 * drawn in; the marks are scaled from it onto whatever size the video comes out at.
 */
data class VideoEdit(
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val sourceDurationMs: Long = 0L,
    val muted: Boolean = false,
    val maxShortSide: Int? = null,
    val crop: VideoCrop? = null,
    val marks: List<EditMark> = emptyList(),
    val marksCanvas: Size = Size.Zero,
    val adjust: ColorAdjust = ColorAdjust(),
) {
    val trimmed: Boolean
        get() = startMs > 0L || (sourceDurationMs > 0L && endMs in 1 until sourceDurationMs)

    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)

    val hasMarks: Boolean
        get() = marks.isNotEmpty() && marksCanvas.width > 0f && marksCanvas.height > 0f

    val hasEdits: Boolean
        get() = trimmed || muted || crop != null || marks.isNotEmpty() || !adjust.pristine || maxShortSide != null

    /** A trim is only known once the source's length is: the preview fills it in on open. */
    fun withSource(durationMs: Long): VideoEdit =
        if (endMs > 0L) copy(sourceDurationMs = durationMs) else copy(sourceDurationMs = durationMs, endMs = durationMs)

    fun geometry(sourceWidth: Float, sourceHeight: Float): VideoGeometry =
        VideoGeometry.resolve(crop, sourceWidth, sourceHeight)

    fun signature(output: VideoSize): String = "$this|$output"

    companion object {
        /** The shortest piece the trimmer leaves, the original's `kMinTrimDuration`. */
        const val MIN_TRIM_MS = 800L
    }
}
