package pw.komet.app.frontend.settings

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrScanGeometryTest {
    private val layout = Size(400f, 800f)

    private fun assertNear(expected: Offset, actual: Offset) {
        assertEquals(expected.x, actual.x, 0.01f)
        assertEquals(expected.y, actual.y, 0.01f)
    }

    private fun toLayout(point: Offset, rotation: Int, mirrored: Boolean = false) =
        QrScanGeometry.toLayout(point, imageWidth = 640, imageHeight = 480, rotationDegrees = rotation, layout = layout, mirrored = mirrored)

    @Test
    fun theFrameRestsAboveTheMiddleAt68PerCentOfTheShorterSide() {
        val rect = QrScanGeometry.defaultFinder(layout)
        assertEquals(272f, rect.width, 0.01f)
        assertEquals(64f, rect.left, 0.01f)
        assertEquals(400f - 136f - 48f, rect.top, 0.01f)
    }

    @Test
    fun aSensorFrameTurnedAQuarterLandsUprightOnTheCroppedScreen() {
        assertNear(Offset(200f, 400f), toLayout(Offset(320f, 240f), 90))
        assertNear(Offset(500f, 0f), toLayout(Offset(0f, 0f), 90))
        assertNear(Offset(-100f, 0f), toLayout(Offset(0f, 0f), 90, mirrored = true))
        assertNear(Offset(500f, 800f), toLayout(Offset(640f, 0f), 90))
        assertNear(Offset(500f, 800f), toLayout(Offset(0f, 480f), 270))
        assertNear(Offset(200f, 400f), toLayout(Offset(320f, 240f), 0))
    }

    @Test
    fun theSquareTakesTheWholeCodeAndStaysOnScreen() {
        val points = listOf(Offset(100f, 300f), Offset(300f, 300f), Offset(100f, 500f))
        val rect = QrScanGeometry.finderAround(points, layout, padding = 14f)!!
        assertEquals(200f, rect.center.x, 0.01f)
        assertEquals(400f, rect.center.y, 0.01f)
        assertEquals(200f * 1.3f + 28f, rect.width, 0.01f)
        assertTrue(QrScanGeometry.finderAround(listOf(Offset(0f, 0f), Offset(399f, 0f), Offset(0f, 399f)), layout, 14f)!!.left >= 0f)
        assertNull(QrScanGeometry.finderAround(points.take(2), layout, 14f))
    }
}
