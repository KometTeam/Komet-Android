package pw.komet.app.data.media.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.media.crop.CropGeometry
import pw.komet.app.data.media.crop.CropRect
import pw.komet.app.data.media.crop.CropState
import pw.komet.app.data.media.edit.ColorAdjust

class VideoGeometryTest {
    private val viewportWidth = 1000f
    private val viewportHeight = 1600f

    @Test
    fun noCropKeepsTheWholeFrameInPlace() {
        val geometry = VideoGeometry.resolve(null, 1920f, 1080f)

        assertTrue(geometry.isFullFrame)
        assertFalse(geometry.turned)
        assertNull(geometry.deviceCrop())
        assertEquals(VideoSize(1920, 1080), geometry.outputSize(null))
        assertPoint(0f, 0f, geometry.mapToOutput(0f, 0f))
        assertPoint(1920f, 1080f, geometry.mapToOutput(1920f, 1080f))
    }

    @Test
    fun anUntouchedCropFrameKeepsEverything() {
        val fitted = CropGeometry(1920f, 1080f).fittedRect(viewportWidth, viewportHeight)
        val crop = VideoCrop(CropState(cropNorm = fitted.normalized(viewportWidth, viewportHeight)), viewportWidth, viewportHeight)

        val geometry = VideoGeometry.resolve(crop, 1920f, 1080f)

        assertRect(CropRect.Full, geometry.cropNorm)
        assertEquals(VideoSize(1920, 1080), geometry.outputSize(null))
    }

    @Test
    fun aQuarterTurnStandsTheFrameUp() {
        val turned = CropGeometry(1920f, 1080f, quarterTurns = 1)
        val fitted = turned.fittedRect(viewportWidth, viewportHeight)
        val crop = VideoCrop(
            CropState(quarterTurns = 1, cropNorm = fitted.normalized(viewportWidth, viewportHeight)),
            viewportWidth,
            viewportHeight,
        )

        val geometry = VideoGeometry.resolve(crop, 1920f, 1080f)

        assertEquals(VideoSize(1080, 1920), geometry.outputSize(null))
        assertEquals(90f, geometry.rotationDegrees, 0.01f)
        assertPoint(0f, 1920f, geometry.mapToOutput(0f, 0f))
        assertPoint(1080f, 0f, geometry.mapToOutput(1920f, 1080f))
    }

    @Test
    fun aFlipTurnsTheOtherWayForMedia3() {
        val flipped = VideoGeometry(1920f, 1080f, phi = (-Math.PI / 2).toFloat(), flipH = true)

        assertEquals(-90f, flipped.rotationDegrees, 0.01f)
        assertTrue(flipped.turned)
    }

    @Test
    fun theLeftHalfIsKeptAsTheLeftHalf() {
        val fitted = CropGeometry(1920f, 1080f).fittedRect(viewportWidth, viewportHeight)
        val half = CropRect(fitted.left, fitted.top, fitted.centerX, fitted.bottom)
        val crop = VideoCrop(CropState(cropNorm = half.normalized(viewportWidth, viewportHeight)), viewportWidth, viewportHeight)

        val geometry = VideoGeometry.resolve(crop, 1920f, 1080f)

        assertRect(CropRect(0f, 0f, 0.5f, 1f), geometry.cropNorm)
        assertEquals(VideoSize(960, 1080), geometry.outputSize(null))
        assertArrayEquals(floatArrayOf(-1f, 0f, -1f, 1f), geometry.deviceCrop(), 0.001f)
        assertPoint(0f, 0f, geometry.mapToOutput(0f, 0f))
        assertEquals(VideoSize(540, 608), geometry.outputSize(540))
    }

    @Test
    fun theGlMatrixCarriesTheSameColourChange() {
        assertNull(glColorMatrix(null))
        val gl = glColorMatrix(ColorAdjust(warmth = 1f).matrix())!!

        assertEquals(1f, gl[0], 0.0001f)
        assertEquals(25f / 255f, gl[12], 0.0001f)
        assertEquals(0f, gl[13], 0.0001f)
        assertEquals(-25f / 255f, gl[14], 0.0001f)
        assertEquals(1f, gl[15], 0.0001f)
    }

    private fun assertPoint(x: Float, y: Float, actual: Pair<Float, Float>) {
        assertEquals(x, actual.first, 0.5f)
        assertEquals(y, actual.second, 0.5f)
    }

    private fun assertRect(expected: CropRect, actual: CropRect) {
        assertEquals(expected.left, actual.left, 0.001f)
        assertEquals(expected.top, actual.top, 0.001f)
        assertEquals(expected.right, actual.right, 0.001f)
        assertEquals(expected.bottom, actual.bottom, 0.001f)
    }
}
