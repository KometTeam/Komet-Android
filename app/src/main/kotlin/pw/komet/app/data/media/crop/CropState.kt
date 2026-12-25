package pw.komet.app.data.media.crop

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A rectangle in whatever space its owner works in — the viewport while the frame is dragged,
 * a fraction of it once the crop is stored. Plain numbers on purpose: how a photo is cropped
 * is not a question about Compose or about Android, and this way it can be reasoned about and
 * tested without either.
 */
data class CropRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    fun scaled(width: Float, height: Float): CropRect =
        CropRect(left * width, top * height, right * width, bottom * height)

    fun normalized(width: Float, height: Float): CropRect =
        CropRect(left / width, top / height, right / width, bottom / height)

    companion object {
        val Full = CropRect(0f, 0f, 1f, 1f)
    }
}

/** What the crop editor remembers about a photo, the original's `CropState`. */
data class CropState(
    val quarterTurns: Int = 0,
    val flipH: Boolean = false,
    val straightenDeg: Float = 0f,
    val cropNorm: CropRect = CropRect.Full,
) {
    /** A straighten of less than a twentieth of a degree is the same picture, as in the original. */
    fun sameAs(other: CropState): Boolean =
        quarterTurns == other.quarterTurns &&
            flipH == other.flipH &&
            abs(straightenDeg - other.straightenDeg) < 0.05f &&
            cropNorm == other.cropNorm
}

/**
 * Where the source sits under the crop frame: a port of the original's `CropGeometry`.
 *
 * The transform itself is left to the caller — the editor builds a Compose matrix and the
 * baker an Android one — so only the two numbers that decide it live here: the angle and the
 * scale at which the frame is still covered by the picture.
 */
class CropGeometry(
    private val sourceWidth: Float,
    private val sourceHeight: Float,
    private val quarterTurns: Int = 0,
    val flipH: Boolean = false,
    straightenDeg: Float = 0f,
) {
    val radians: Float = (straightenDeg * PI_OVER_180) - quarterTurns * (PI_OVER_2)

    val degrees: Float get() = radians / PI_OVER_180

    private val orientedWidth: Float get() = if (quarterTurns % 2 != 0) sourceHeight else sourceWidth
    private val orientedHeight: Float get() = if (quarterTurns % 2 != 0) sourceWidth else sourceHeight

    private val rotatedWidth: Float
        get() = sourceWidth * abs(cos(radians)) + sourceHeight * abs(sin(radians))
    private val rotatedHeight: Float
        get() = sourceWidth * abs(sin(radians)) + sourceHeight * abs(cos(radians))

    /** The scale at which the whole picture fits the viewport with the original's 0.9 margin. */
    fun baseScale(viewportWidth: Float, viewportHeight: Float): Float {
        if (orientedWidth <= 0f || orientedHeight <= 0f) return 1f
        if (viewportWidth <= 0f || viewportHeight <= 0f) return 1f
        return min(viewportWidth / orientedWidth, viewportHeight / orientedHeight) * MARGIN
    }

    fun fittedRect(viewportWidth: Float, viewportHeight: Float): CropRect {
        val scale = baseScale(viewportWidth, viewportHeight)
        val halfWidth = orientedWidth * scale / 2f
        val halfHeight = orientedHeight * scale / 2f
        val centerX = viewportWidth / 2f
        val centerY = viewportHeight / 2f
        return CropRect(centerX - halfWidth, centerY - halfHeight, centerX + halfWidth, centerY + halfHeight)
    }

    /**
     * Big enough that every corner of the frame still lands on the picture: a straightened
     * photo has to grow, or the frame would show the empty corners it turned away from.
     */
    fun scaleFor(viewportWidth: Float, viewportHeight: Float, crop: CropRect): Float {
        val base = baseScale(viewportWidth, viewportHeight)
        val centerX = viewportWidth / 2f
        val centerY = viewportHeight / 2f
        val c = cos(-radians)
        val s = sin(-radians)
        var needed = 0f
        val corners = listOf(
            crop.left to crop.top,
            crop.right to crop.top,
            crop.left to crop.bottom,
            crop.right to crop.bottom,
        )
        corners.forEach { (x, y) ->
            val rx = x - centerX
            val ry = y - centerY
            val lx = rx * c - ry * s
            val ly = rx * s + ry * c
            needed = max(needed, max(abs(lx) / (sourceWidth / 2f), abs(ly) / (sourceHeight / 2f)))
        }
        return max(base, needed)
    }

    /**
     * The frame as a fraction of the ROTATED picture's bounding box — how a video export,
     * which turns the whole frame first and crops the result, has to be told what to keep.
     */
    fun cropInRotated(viewportWidth: Float, viewportHeight: Float, crop: CropRect): CropRect {
        val scale = scaleFor(viewportWidth, viewportHeight, crop)
        if (scale <= 0f || rotatedWidth <= 0f || rotatedHeight <= 0f) return CropRect.Full
        val centerX = viewportWidth / 2f
        val centerY = viewportHeight / 2f
        fun x(value: Float) = ((rotatedWidth / 2f + (value - centerX) / scale) / rotatedWidth).coerceIn(0f, 1f)
        fun y(value: Float) = ((rotatedHeight / 2f + (value - centerY) / scale) / rotatedHeight).coerceIn(0f, 1f)
        return CropRect(x(crop.left), y(crop.top), x(crop.right), y(crop.bottom))
    }

    companion object {
        /** The picture rests at 0.9 of the viewport, so the frame can be grabbed at its edges. */
        const val MARGIN = 0.9f
        private const val PI_OVER_180 = (Math.PI / 180.0).toFloat()
        private const val PI_OVER_2 = (Math.PI / 2.0).toFloat()
    }
}
