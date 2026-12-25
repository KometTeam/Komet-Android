package pw.komet.app.data.media.video

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How big a sent video comes out: the original's quality steps, output size and the bitrate
 * its size estimate is read from. Pure, so the header's "~12.3 MB" can be tested.
 */
object VideoSizing {
    val QUALITY_STEPS = listOf(144, 240, 360, 480, 720, 1080)

    /** The natural size, shrunk so its short side is at most [maxShortSide], sides even. */
    fun outputSize(width: Float, height: Float, maxShortSide: Int?): VideoSize {
        if (width <= 0f || height <= 0f) return VideoSize(2, 2)
        var w = width
        var h = height
        val short = min(w, h)
        if (maxShortSide != null && short > maxShortSide) {
            val k = maxShortSide / short
            w *= k
            h *= k
        }
        return VideoSize(even(w), even(h))
    }

    /** Every step below the video's own short side, then the video's own. */
    fun qualityOptions(naturalShortSide: Int): List<Int> =
        QUALITY_STEPS.filter { it < naturalShortSide } + naturalShortSide

    fun bitrate(size: VideoSize, fps: Float): Int {
        val rate = size.width.toDouble() * size.height * (if (fps <= 0f) 30f else fps) * BITS_PER_PIXEL
        return rate.roundToInt().coerceIn(MIN_BITRATE, MAX_BITRATE)
    }

    fun estimatedBytes(size: VideoSize, fps: Float, durationMs: Long): Long =
        (bitrate(size, fps).toDouble() * durationMs / 8000.0).roundToInt().toLong()

    private fun even(value: Float): Int = max(2, (value / 2f).roundToInt() * 2)

    private const val BITS_PER_PIXEL = 0.09
    private const val MIN_BITRATE = 300_000
    private const val MAX_BITRATE = 12_000_000
}
