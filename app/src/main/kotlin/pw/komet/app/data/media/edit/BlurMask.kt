package pw.komet.app.data.media.edit

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

enum class BlurMode { Off, Radial, Linear }

/**
 * What stays sharp when the blur tab is on: a port of the original's blur handles.
 *
 * The centre and both radii are fractions of the picture, never pixels, so the same mask
 * describes the preview and the bake, which see the photo at two different sizes. The
 * original's rotation axis is fixed at zero and so is this one — its linear blur is always
 * horizontal bands.
 */
data class BlurMask(
    val mode: BlurMode = BlurMode.Off,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val inner: Float = 0.18f,
    val outer: Float = 0.34f,
) {
    val enabled: Boolean get() = mode != BlurMode.Off

    /** Radial radii read against the shortest side, linear bands against the height. */
    fun denominator(width: Float, height: Float): Float =
        if (mode == BlurMode.Radial) min(width, height) else height

    fun distanceAt(x: Float, y: Float, width: Float, height: Float): Float {
        val cx = centerX * width
        val cy = centerY * height
        return if (mode == BlurMode.Radial) hypot(x - cx, y - cy) else abs(y - cy)
    }

    fun handleAt(x: Float, y: Float, width: Float, height: Float): Int {
        val denominator = denominator(width, height)
        val distance = distanceAt(x, y, width, height)
        val toInner = abs(distance - inner * denominator)
        val toOuter = abs(distance - outer * denominator)
        return when {
            toInner < toOuter && toInner < HANDLE_REACH -> HANDLE_INNER
            toOuter < HANDLE_REACH -> HANDLE_OUTER
            else -> HANDLE_CENTER
        }
    }

    fun dragged(
        handle: Int,
        x: Float,
        y: Float,
        dx: Float,
        dy: Float,
        width: Float,
        height: Float,
    ): BlurMask {
        if (width <= 0f || height <= 0f) return this
        val denominator = denominator(width, height).takeIf { it > 0f } ?: return this
        val reach = distanceAt(x, y, width, height) / denominator
        return when (handle) {
            HANDLE_INNER -> copy(inner = reach.coerceIn(MIN_INNER, outer))
            HANDLE_OUTER -> copy(outer = reach.coerceIn(inner, MAX_OUTER))
            else -> copy(
                centerX = (centerX + dx / width).coerceIn(0f, 1f),
                centerY = (centerY + dy / height).coerceIn(0f, 1f),
            )
        }
    }

    /** The four stops of the linear mask, kept in order however far the centre has slid. */
    fun linearStops(): FloatArray {
        val s0 = (centerY - outer).coerceIn(0f, 1f)
        val s1 = maxOf((centerY - inner).coerceIn(0f, 1f), s0)
        val s2 = maxOf((centerY + inner).coerceIn(0f, 1f), s1)
        val s3 = maxOf((centerY + outer).coerceIn(0f, 1f), s2)
        return floatArrayOf(s0, s1, s2, s3)
    }

    /** Where the radial mask stops being fully sharp, as a fraction of its own radius. */
    fun radialInnerStop(): Float = if (outer > 0f) (inner / outer).coerceIn(0f, 1f) else 1f

    companion object {
        const val HANDLE_CENTER = 0
        const val HANDLE_INNER = 1
        const val HANDLE_OUTER = 2
        const val HANDLE_REACH = 44f
        private const val MIN_INNER = 0.02f
        private const val MAX_OUTER = 1.6f
    }
}
