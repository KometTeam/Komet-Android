package pw.komet.app.data.media.edit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorAdjustTest {
    @Test
    fun untouchedSlidersLeaveEveryPixelAlone() {
        val adjust = ColorAdjust()
        val pixels = intArrayOf(argb(255, 12, 130, 250), argb(40, 0, 255, 7))

        applyColorMatrix(pixels, adjust.matrix())

        assertTrue(adjust.pristine)
        assertArrayEquals(intArrayOf(argb(255, 12, 130, 250), argb(40, 0, 255, 7)), pixels)
    }

    @Test
    fun warmthMovesRedUpAndBlueDownByTheSameAmount() {
        assertEquals(argb(255, 153, 128, 103), adjusted(ColorAdjust(warmth = 1f), argb(255, 128, 128, 128)))
    }

    @Test
    fun exposureScalesAndClips() {
        assertEquals(argb(255, 200, 255, 0), adjusted(ColorAdjust(exposure = 1f), argb(255, 100, 200, 0)))
    }

    @Test
    fun noSaturationLeavesTheLuma() {
        val gray = adjusted(ColorAdjust(saturation = -1f), argb(255, 255, 0, 0))

        assertEquals(argb(255, 54, 54, 54), gray)
    }

    @Test
    fun contrastWorksOnWhatExposureAlreadyChanged() {
        val pixel = adjusted(ColorAdjust(exposure = 0.5f, contrast = 1f), argb(255, 100, 100, 100))

        assertEquals(172, (pixel shr 16) and 0xFF)
    }

    @Test
    fun alphaIsNeverTouched() {
        val pixel = adjusted(ColorAdjust(enhance = 1f, exposure = 0.4f, warmth = -0.3f), argb(77, 90, 60, 30))

        assertEquals(77, pixel ushr 24)
    }

    @Test
    fun theVignetteDarkensTheCornersToSixtyPercentAtMost() {
        assertEquals(0.3f, ColorAdjust(vignette = 0.5f).vignetteAlpha, 0.0001f)
        assertEquals(0.6f, ColorAdjust(vignette = 1f).vignetteAlpha, 0.0001f)
        assertTrue(ColorAdjust(vignette = 0.2f).colorPristine)
    }

    private fun adjusted(adjust: ColorAdjust, pixel: Int): Int =
        intArrayOf(pixel).also { applyColorMatrix(it, adjust.matrix()) }[0]
}

internal fun argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
