package pw.komet.app.data.media.crop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CropGeometryTest {
    private val viewportWidth = 1000f
    private val viewportHeight = 2000f

    @Test
    fun theWholePictureRestsAtNineTenthsOfTheViewport() {
        val geometry = CropGeometry(sourceWidth = 4000f, sourceHeight = 2000f)
        val fitted = geometry.fittedRect(viewportWidth, viewportHeight)

        assertEquals(viewportWidth * CropGeometry.MARGIN, fitted.width, 0.01f)
        assertEquals(fitted.width / 2f, fitted.height, 0.01f)
        assertEquals(viewportWidth / 2f, fitted.centerX, 0.01f)
        assertEquals(viewportHeight / 2f, fitted.centerY, 0.01f)
    }

    @Test
    fun aQuarterTurnSwapsTheSidesOfThePictureAndFitsItAnew() {
        val upright = CropGeometry(4000f, 2000f).fittedRect(viewportWidth, viewportHeight)
        val turned = CropGeometry(4000f, 2000f, quarterTurns = 1).fittedRect(viewportWidth, viewportHeight)

        assertEquals(2f, upright.width / upright.height, 0.01f)
        assertEquals(0.5f, turned.width / turned.height, 0.01f)
        assertTrue(turned.width <= viewportWidth * CropGeometry.MARGIN + 0.01f)
        assertTrue(turned.height <= viewportHeight * CropGeometry.MARGIN + 0.01f)
    }

    @Test
    fun anUntouchedFrameNeedsNoMoreThanTheFittingScale() {
        val geometry = CropGeometry(3000f, 4000f)
        val fitted = geometry.fittedRect(viewportWidth, viewportHeight)

        assertEquals(
            geometry.baseScale(viewportWidth, viewportHeight),
            geometry.scaleFor(viewportWidth, viewportHeight, fitted),
            0.001f,
        )
    }

    @Test
    fun aStraightenedPictureGrowsSoTheFrameStaysCovered() {
        val straight = CropGeometry(3000f, 4000f)
        val tilted = CropGeometry(3000f, 4000f, straightenDeg = 12f)
        val frame = straight.fittedRect(viewportWidth, viewportHeight)

        assertTrue(
            tilted.scaleFor(viewportWidth, viewportHeight, frame) >
                straight.scaleFor(viewportWidth, viewportHeight, frame),
        )
    }

    @Test
    fun aStraightenedFrameStaysOnThePicture() {
        val geometry = CropGeometry(917f, 2048f, straightenDeg = 8.5f)
        val frame = CropRect(186f, 211f, 899f, 1690f)
        val scale = geometry.scaleFor(viewportWidth, 1840f, frame)

        listOf(
            frame.left to frame.top,
            frame.right to frame.top,
            frame.left to frame.bottom,
            frame.right to frame.bottom,
        ).forEach { (x, y) ->
            val (imageX, imageY) = imagePoint(geometry, 917f, 2048f, scale, viewportWidth, 1840f, x, y)
            assertTrue("x=$imageX", imageX >= -0.5f && imageX <= 917.5f)
            assertTrue("y=$imageY", imageY >= -0.5f && imageY <= 2048.5f)
        }
    }

    /** Undoes what the editor draws: viewport point back to the pixel of the source under it. */
    private fun imagePoint(
        geometry: CropGeometry,
        sourceWidth: Float,
        sourceHeight: Float,
        scale: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        x: Float,
        y: Float,
    ): Pair<Float, Float> {
        val dx = x - viewportWidth / 2f
        val dy = y - viewportHeight / 2f
        val c = kotlin.math.cos(-geometry.radians)
        val s = kotlin.math.sin(-geometry.radians)
        val rx = dx * c - dy * s
        val ry = dx * s + dy * c
        return (rx / scale + sourceWidth / 2f) to (ry / scale + sourceHeight / 2f)
    }

    @Test
    fun aQuarterTurnIsAQuarterOfATurn() {
        assertEquals(-90f, CropGeometry(10f, 10f, quarterTurns = 1).degrees, 0.001f)
        assertEquals(-45f, CropGeometry(10f, 10f, quarterTurns = 1, straightenDeg = 45f).degrees, 0.001f)
    }

    @Test
    fun aStraightenOfLessThanATwentiethOfADegreeIsTheSamePicture() {
        val state = CropState(straightenDeg = 3f)

        assertTrue(state.sameAs(state.copy(straightenDeg = 3.04f)))
        assertFalse(state.sameAs(state.copy(straightenDeg = 3.2f)))
        assertFalse(state.sameAs(state.copy(flipH = true)))
    }

    @Test
    fun aFrameIsStoredAsAFractionOfTheViewportAndComesBackWhole() {
        val frame = CropRect(100f, 200f, 700f, 1400f)
        val restored = frame.normalized(viewportWidth, viewportHeight).scaled(viewportWidth, viewportHeight)

        assertTrue(abs(frame.left - restored.left) < 0.001f)
        assertTrue(abs(frame.bottom - restored.bottom) < 0.001f)
    }
}
