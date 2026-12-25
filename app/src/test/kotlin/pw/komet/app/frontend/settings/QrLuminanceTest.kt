package pw.komet.app.frontend.settings

import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Frames drawn the way web.max.ru draws its sign-in code — rounded modules a hair apart, rounded
 * finder rings, a blank logo in the middle — then blurred, noised and lit unevenly, as a camera
 * on a monitor sees them. One local-threshold attempt (what the scanner did first) lost such
 * frames; [QrLuminance] must read them.
 */
class QrLuminanceTest {
    private val link = "https://max.ru/:auth/3f6c2a1e-7b4d-4e8a-9c5f-0d1e2b3a4c5d"

    private fun inRoundRect(x: Double, y: Double, l: Double, t: Double, r: Double, b: Double, radius: Double): Boolean {
        if (x < l || x > r || y < t || y > b) return false
        val cx = x.coerceIn(l + radius, r - radius)
        val cy = y.coerceIn(t + radius, b - radius)
        return hypot(x - cx, y - cy) <= radius
    }

    private fun frame(module: Int, blur: Int, seed: Long, width: Int = 1280, height: Int = 960): ByteArray {
        val matrix = Encoder.encode(link, ErrorCorrectionLevel.H).matrix
        val n = matrix.width
        val ox = (width - n * module) / 2
        val oy = (height - n * module) / 2
        val logo = 9
        val logoStart = (n - logo) / 2
        val finders = listOf(0 to 0, n - 7 to 0, 0 to n - 7)
        val dark = Array(height) { BooleanArray(width) }
        for (y in 0 until height) for (x in 0 until width) {
            val u = (x - ox).toDouble() / module
            val v = (y - oy).toDouble() / module
            if (u < 0 || v < 0 || u >= n || v >= n) continue
            val finder = finders.firstOrNull { (fx, fy) -> u >= fx && u < fx + 7 && v >= fy && v < fy + 7 }
            dark[y][x] = when {
                finder != null -> {
                    val a = u - finder.first
                    val b = v - finder.second
                    (inRoundRect(a, b, 0.0, 0.0, 7.0, 7.0, 2.0) && !inRoundRect(a, b, 1.0, 1.0, 6.0, 6.0, 1.4)) ||
                        inRoundRect(a, b, 2.0, 2.0, 5.0, 5.0, 1.0)
                }
                u >= logoStart && u < logoStart + logo && v >= logoStart && v < logoStart + logo -> false
                matrix.get(u.toInt(), v.toInt()).toInt() == 1 -> {
                    inRoundRect(u - u.toInt(), v - v.toInt(), 0.06, 0.06, 0.94, 0.94, 0.35)
                }
                else -> false
            }
        }
        val plain = Array(height) { y -> IntArray(width) { x -> if (dark[y][x]) 55 else 195 } }
        val blurred = if (blur == 0) plain else Array(height) { y ->
            IntArray(width) { x ->
                var sum = 0
                var count = 0
                for (dy in -blur..blur) for (dx in -blur..blur) {
                    val yy = y + dy
                    val xx = x + dx
                    if (yy in 0 until height && xx in 0 until width) {
                        sum += plain[yy][xx]
                        count++
                    }
                }
                sum / count
            }
        }
        val random = Random(seed)
        val out = ByteArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            val value = blurred[y][x] + (random.nextGaussian() * 9).toInt() + x * 25 / width
            out[y * width + x] = max(0, min(255, value)).toByte()
        }
        return out
    }

    @Test
    fun theWebSignInsRoundedCodeIsReadThroughBlurAndNoise() {
        for ((module, blur) in listOf(14 to 3, 10 to 2, 8 to 1, 7 to 2, 6 to 1)) {
            val decoded = QrLuminance.decode(frame(module, blur, seed = module * 31L + blur), 1280, 1280, 960)
            assertEquals("module $module blur $blur", link, decoded?.text)
            assertTrue(decoded!!.points.size >= 3)
        }
    }

    @Test
    fun oneLocalThresholdAttemptAloneLosesSomeOfThem() {
        val lost = listOf(14 to 3, 10 to 2, 8 to 1, 7 to 2, 6 to 1).count { (module, blur) ->
            val source = PlanarYUVLuminanceSource(frame(module, blur, seed = module * 31L + blur), 1280, 960, 0, 0, 1280, 960, false)
            runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))) }.isFailure
        }
        assertTrue("lost $lost", lost > 0)
    }

    @Test
    fun theFinderCentresComeBackInTheFramesPixelsWhenReadAtHalfSize() {
        val decoded = QrLuminance.decode(frame(14, 3, seed = 7), 1280, 1280, 960)!!
        val xs = decoded.points.map { it.first }
        val ys = decoded.points.map { it.second }
        assertTrue(xs.all { it in 200f..1080f } && ys.all { it in 100f..860f })
    }

    @Test
    fun aLightCodeOnADarkScreenIsReadToo() {
        for ((module, blur) in listOf(10 to 2, 7 to 1)) {
            val inverted = frame(module, blur, seed = module * 17L + blur).map { (255 - (it.toInt() and 0xFF)).toByte() }.toByteArray()
            assertEquals("module $module blur $blur", link, QrLuminance.decode(inverted, 1280, 1280, 960)?.text)
        }
    }

    @Test
    fun aFrameWithNoCodeReadsAsNothing() {
        val random = Random(1)
        val noise = ByteArray(640 * 480) { (120 + random.nextGaussian() * 30).toInt().coerceIn(0, 255).toByte() }
        assertNull(QrLuminance.decode(noise, 640, 640, 480))
    }
}
