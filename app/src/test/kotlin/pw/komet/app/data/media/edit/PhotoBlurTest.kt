package pw.komet.app.data.media.edit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoBlurTest {
    @Test
    fun aFlatPictureStaysFlat() {
        val pixels = IntArray(20 * 10) { argb(255, 90, 40, 200) }

        PhotoBlur.blur(pixels, 20, 10, radius = 3)

        pixels.forEach { assertEquals(argb(255, 90, 40, 200), it) }
    }

    @Test
    fun aBrightPatchSpreadsWithoutLosingItsLight() {
        val size = 41
        val pixels = IntArray(size * size) { argb(255, 0, 0, 0) }
        for (y in 18..22) for (x in 18..22) pixels[y * size + x] = argb(255, 255, 255, 255)

        PhotoBlur.blur(pixels, size, size, radius = 2)

        val red = pixels.map { (it shr 16) and 0xFF }
        assertTrue(red[20 * size + 20] < 255)
        assertTrue(red[20 * size + 26] > 0)
        assertEquals(0, red[0])
        assertEquals(25 * 255f, red.sum().toFloat(), 25 * 255f * 0.03f)
    }

    @Test
    fun noRadiusIsNoBlur() {
        val pixels = intArrayOf(argb(255, 1, 2, 3), argb(255, 200, 100, 50))

        PhotoBlur.blur(pixels, 2, 1, radius = 0)

        assertArrayEquals(intArrayOf(argb(255, 1, 2, 3), argb(255, 200, 100, 50)), pixels)
    }

    @Test
    fun theRadiusGrowsWithSigma() {
        assertEquals(0, PhotoBlur.radiusFor(0f))
        assertTrue(PhotoBlur.radiusFor(16f) > PhotoBlur.radiusFor(4f))
        assertEquals(16, PhotoBlur.radiusFor(16f))
    }
}
