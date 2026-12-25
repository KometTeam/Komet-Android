package pw.komet.app.data.media

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LottieFrameCacheTest {
    private val width = 9
    private val height = 7

    @Before
    fun setUp() {
        LottieFrameCache.install(ApplicationProvider.getApplicationContext<Context>())
    }

    private fun frame(seed: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height) { i -> if ((i + seed) % 3 == 0) 0 else (0xFF shl 24) or (i * 2654435 + seed * 97) and 0xFFFFFF or (0xFF shl 24) }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    private fun pixels(bitmap: Bitmap): IntArray =
        IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }

    @Test
    fun framesComeBackExactlyAsTheyWereWritten() {
        val file = LottieFrameCache.fileFor("https://example/a.json", width, height, 30)!!
        file.delete()
        val frames = (0 until 4).map(::frame)
        val writer = LottieFrameCache.writer(file, width, height)!!
        frames.forEach(writer::append)
        assertTrue(writer.finish())

        val reader = LottieFrameCache.open(file, width, height, frames.size)
        assertNotNull(reader)
        val target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (index in listOf(2, 0, 3, 1)) {
            assertTrue(reader!!.read(index, target))
            assertArrayEquals(pixels(frames[index]), pixels(target))
        }
        reader!!.close()
    }

    @Test
    fun aFileForAnotherShapeIsDroppedAndAnAbortedOneNeverAppears() {
        val file = LottieFrameCache.fileFor("https://example/b.json", width, height, 30)!!
        file.delete()
        val writer = LottieFrameCache.writer(file, width, height)!!
        writer.append(frame(1))
        writer.abort()
        assertFalse(file.exists())
        assertEquals(0, file.parentFile!!.listFiles()!!.count { it.name.startsWith(file.name) })

        val complete = LottieFrameCache.writer(file, width, height)!!
        complete.append(frame(1))
        assertTrue(complete.finish())
        assertNull(LottieFrameCache.open(file, width, height, 2))
        assertFalse(file.exists())
    }

    @Test
    fun theKeyIncludesSizeAndRate() {
        val a = LottieFrameCache.fileFor("k", 10, 10, 30)
        assertTrue(a != LottieFrameCache.fileFor("k", 10, 11, 30))
        assertTrue(a != LottieFrameCache.fileFor("k", 10, 10, 60))
        assertEquals(a, LottieFrameCache.fileFor("k", 10, 10, 30))
    }
}
