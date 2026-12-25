package pw.komet.app.data.media.edit

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The blurred layer under the sharp one, both in the editor and in what it bakes.
 *
 * Android has no blur of its own below API 31, so this is three box passes — the usual
 * stand-in for a Gaussian — over plain pixels, which also makes it testable without a
 * device. The work is done on a copy no larger than [MAX_SIDE]: at the radii this editor
 * uses the picture is unrecognisable anyway, and blurring 12 megapixels directly would cost
 * seconds for a result nobody can tell apart.
 */
object PhotoBlur {
    const val MAX_SIDE = 1024
    private const val PASSES = 3

    fun radiusFor(sigma: Float): Int =
        max(0, ((sqrt(4f * sigma * sigma + 1f) - 1f) / 2f).roundToInt())

    fun blur(pixels: IntArray, width: Int, height: Int, radius: Int) {
        if (radius < 1 || width <= 0 || height <= 0) return
        val temp = IntArray(pixels.size)
        repeat(PASSES) {
            blurRows(pixels, temp, width, height, radius)
            blurColumns(temp, pixels, width, height, radius)
        }
    }

    /** A blurred copy at working size; the caller draws it back over the full picture. */
    fun blurredCopy(source: Bitmap, sigma: Float): Bitmap? {
        val longest = max(source.width, source.height)
        if (longest <= 0) return null
        val scale = if (longest > MAX_SIDE) MAX_SIDE.toFloat() / longest else 1f
        val width = max(1, (source.width * scale).roundToInt())
        val height = max(1, (source.height * scale).roundToInt())
        val scaled = runCatching { Bitmap.createScaledBitmap(source, width, height, true) }.getOrNull()
            ?: return null
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        blur(pixels, width, height, radiusFor(sigma * scale))
        val output = runCatching { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
            .getOrNull()
        if (output == null) {
            if (scaled !== source) scaled.recycle()
            return null
        }
        output.setPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== source) scaled.recycle()
        return output
    }

    private fun blurRows(source: IntArray, target: IntArray, width: Int, height: Int, radius: Int) {
        val window = radius * 2 + 1
        for (y in 0 until height) {
            val row = y * width
            var alpha = 0
            var red = 0
            var green = 0
            var blue = 0
            for (offset in -radius..radius) {
                val pixel = source[row + offset.coerceIn(0, width - 1)]
                alpha += pixel ushr 24
                red += (pixel shr 16) and 0xFF
                green += (pixel shr 8) and 0xFF
                blue += pixel and 0xFF
            }
            for (x in 0 until width) {
                target[row + x] = pack(alpha, red, green, blue, window)
                val leaving = source[row + (x - radius).coerceIn(0, width - 1)]
                val entering = source[row + (x + radius + 1).coerceIn(0, width - 1)]
                alpha += (entering ushr 24) - (leaving ushr 24)
                red += ((entering shr 16) and 0xFF) - ((leaving shr 16) and 0xFF)
                green += ((entering shr 8) and 0xFF) - ((leaving shr 8) and 0xFF)
                blue += (entering and 0xFF) - (leaving and 0xFF)
            }
        }
    }

    private fun blurColumns(source: IntArray, target: IntArray, width: Int, height: Int, radius: Int) {
        val window = radius * 2 + 1
        for (x in 0 until width) {
            var alpha = 0
            var red = 0
            var green = 0
            var blue = 0
            for (offset in -radius..radius) {
                val pixel = source[offset.coerceIn(0, height - 1) * width + x]
                alpha += pixel ushr 24
                red += (pixel shr 16) and 0xFF
                green += (pixel shr 8) and 0xFF
                blue += pixel and 0xFF
            }
            for (y in 0 until height) {
                target[y * width + x] = pack(alpha, red, green, blue, window)
                val leaving = source[(y - radius).coerceIn(0, height - 1) * width + x]
                val entering = source[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                alpha += (entering ushr 24) - (leaving ushr 24)
                red += ((entering shr 16) and 0xFF) - ((leaving shr 16) and 0xFF)
                green += ((entering shr 8) and 0xFF) - ((leaving shr 8) and 0xFF)
                blue += (entering and 0xFF) - (leaving and 0xFF)
            }
        }
    }

    /** Rounded, not truncated: three passes of truncation would darken the whole layer. */
    private fun pack(alpha: Int, red: Int, green: Int, blue: Int, window: Int): Int {
        val half = window / 2
        return ((alpha + half) / window shl 24) or
            ((red + half) / window shl 16) or
            ((green + half) / window shl 8) or
            (blue + half) / window
    }
}
