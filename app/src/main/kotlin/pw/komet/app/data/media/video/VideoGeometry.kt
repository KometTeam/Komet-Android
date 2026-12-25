package pw.komet.app.data.media.video

import pw.komet.app.data.media.crop.CropGeometry
import pw.komet.app.data.media.crop.CropRect
import pw.komet.app.data.media.crop.CropState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A crop made on a still of the video, with the viewport it was made in. */
data class VideoCrop(val state: CropState, val viewportWidth: Float, val viewportHeight: Float)

/**
 * Where the video's pixels go, the original's `VideoGeometry`: the whole frame is turned
 * (and flipped) about its centre, and [cropNorm] keeps a part of that turned frame's bounding
 * box. The live preview, the editors' still and the export each build their own transform
 * from these numbers — the preview a view matrix, the export media3 effects — so they are
 * kept here as plain values.
 */
data class VideoGeometry(
    val sourceWidth: Float,
    val sourceHeight: Float,
    val phi: Float = 0f,
    val flipH: Boolean = false,
    val cropNorm: CropRect = CropRect.Full,
) {
    val rotatedWidth: Float
        get() = sourceWidth * abs(cos(phi)) + sourceHeight * abs(sin(phi))

    val rotatedHeight: Float
        get() = sourceWidth * abs(sin(phi)) + sourceHeight * abs(cos(phi))

    /** The kept part at the source's own resolution. */
    val naturalWidth: Float get() = cropNorm.width * rotatedWidth
    val naturalHeight: Float get() = cropNorm.height * rotatedHeight

    val naturalShortSide: Int
        get() = max(2, min(naturalWidth, naturalHeight).roundToInt())

    val isFullFrame: Boolean get() = cropNorm == CropRect.Full

    val turned: Boolean
        get() = flipH || abs(rotationDegrees) > 0.01f

    /**
     * The angle media3 is given: it turns counter-clockwise, and a flip applied before the
     * turn mirrors the direction too. `0f - x` rather than `-x`: an unturned frame must read
     * as 0, not -0, which a data class does not count as equal.
     */
    val rotationDegrees: Float
        get() {
            val degrees = phi * DEGREES_PER_RADIAN
            return if (flipH) degrees else 0f - degrees
        }

    /** Where the output's origin sits relative to the turned frame's centre. */
    val offsetX: Float get() = rotatedWidth / 2f - cropNorm.left * rotatedWidth
    val offsetY: Float get() = rotatedHeight / 2f - cropNorm.top * rotatedHeight

    fun withSource(width: Float, height: Float): VideoGeometry = copy(sourceWidth = width, sourceHeight = height)

    fun outputSize(maxShortSide: Int?): VideoSize = VideoSizing.outputSize(naturalWidth, naturalHeight, maxShortSide)

    /** A source pixel in output pixels: to the centre, turned, flipped, then placed. */
    fun mapToOutput(x: Float, y: Float): Pair<Float, Float> {
        val cx = x - sourceWidth / 2f
        val cy = y - sourceHeight / 2f
        val rx = cx * cos(phi) - cy * sin(phi)
        val ry = cx * sin(phi) + cy * cos(phi)
        val fx = if (flipH) -rx else rx
        return fx + offsetX to ry + offsetY
    }

    /**
     * The kept part in media3's normalised device coordinates — left, right, bottom, top,
     * with y pointing up — or null when the whole frame is kept.
     */
    fun deviceCrop(): FloatArray? {
        if (isFullFrame) return null
        return floatArrayOf(
            cropNorm.left * 2f - 1f,
            cropNorm.right * 2f - 1f,
            1f - cropNorm.bottom * 2f,
            1f - cropNorm.top * 2f,
        )
    }

    companion object {
        fun resolve(crop: VideoCrop?, sourceWidth: Float, sourceHeight: Float): VideoGeometry {
            if (crop == null || sourceWidth <= 0f || sourceHeight <= 0f) {
                return VideoGeometry(sourceWidth, sourceHeight)
            }
            val state = crop.state
            val geometry = CropGeometry(
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                quarterTurns = state.quarterTurns,
                flipH = state.flipH,
                straightenDeg = state.straightenDeg,
            )
            val frame = state.cropNorm.scaled(crop.viewportWidth, crop.viewportHeight)
            return VideoGeometry(
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                phi = geometry.radians,
                flipH = state.flipH,
                cropNorm = geometry.cropInRotated(crop.viewportWidth, crop.viewportHeight, frame).snappedToFull(),
            )
        }

        /**
         * An untouched frame comes back from the float maths a hair short of the whole picture;
         * it must still read as the whole picture, or the export adds a crop for nothing and the
         * size drifts by a pixel.
         */
        private fun CropRect.snappedToFull(): CropRect {
            val full = abs(left) < FULL_FRAME_SLACK && abs(top) < FULL_FRAME_SLACK &&
                abs(right - 1f) < FULL_FRAME_SLACK && abs(bottom - 1f) < FULL_FRAME_SLACK
            return if (full) CropRect.Full else this
        }

        private const val FULL_FRAME_SLACK = 1e-4f

        private const val DEGREES_PER_RADIAN = (180.0 / Math.PI).toFloat()
    }
}

/**
 * The adjust matrix as media3's `RgbMatrix` takes it: 4x4, column by column, over colours in
 * 0..1 — so the 0..255 offsets are scaled down. Null when there is nothing to change.
 */
fun glColorMatrix(matrix: FloatArray?): FloatArray? {
    val m = matrix ?: return null
    return floatArrayOf(
        m[0], m[5], m[10], 0f,
        m[1], m[6], m[11], 0f,
        m[2], m[7], m[12], 0f,
        m[4] / 255f, m[9] / 255f, m[14] / 255f, 1f,
    )
}
