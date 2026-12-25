package pw.komet.app.data.media.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoAdjustBakerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun warmthReachesTheWrittenFile() {
        val source = picture(64, 64) { _, _ -> argb(255, 128, 128, 128) }

        val baked = bake(source, ColorAdjust(warmth = 1f), BlurMask())
        val center = baked.getPixel(32, 32)

        assertEquals(153f, ((center shr 16) and 0xFF).toFloat(), 4f)
        assertEquals(128f, ((center shr 8) and 0xFF).toFloat(), 4f)
        assertEquals(103f, (center and 0xFF).toFloat(), 4f)
    }

    @Test
    fun theRadialMaskKeepsTheCentreSharpAndBlursTheCorners() {
        val source = picture(200, 200) { x, y ->
            if ((x / 4 + y / 4) % 2 == 0) argb(255, 255, 255, 255) else argb(255, 0, 0, 0)
        }

        val baked = bake(source, ColorAdjust(), BlurMask(BlurMode.Radial, inner = 0.2f, outer = 0.3f))

        assertTrue(spread(baked, 92, 92) > 80f)
        assertTrue(spread(baked, 4, 4) < 30f)
    }

    private fun bake(source: Uri, adjust: ColorAdjust, mask: BlurMask): Bitmap {
        val file = runBlocking { PhotoAdjustBaker.bake(context, source, adjust, mask, ToneCurves()) }
        requireNotNull(file)
        return BitmapFactory.decodeFile(file.path)
    }

    private fun picture(width: Int, height: Int, color: (Int, Int) -> Int): Uri {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) for (x in 0 until width) bitmap.setPixel(x, y, color(x, y))
        val file = File(context.cacheDir, "source-${System.nanoTime()}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }

    private fun spread(bitmap: Bitmap, left: Int, top: Int): Float {
        val values = (top until top + 16).flatMap { y ->
            (left until left + 16).map { x -> ((bitmap.getPixel(x, y) shr 16) and 0xFF).toFloat() }
        }
        val mean = values.average().toFloat()
        return sqrt(values.map { (it - mean) * (it - mean) }.average().toFloat())
    }
}
