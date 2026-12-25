package pw.komet.app.frontend.chats.chat.viewer

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoZoomTest {
    private val width = 1000f
    private val height = 2000f

    /** Where a point of the page lands on screen: scaled about the centre, then moved. */
    private fun PhotoZoom.onScreen(point: Offset): Offset {
        val centre = Offset(width / 2f, height / 2f)
        return centre + offset + (point - centre) * scale
    }

    @Test
    fun aPinchKeepsThePointBetweenTheFingersUnderThem() {
        val zoom = PhotoZoom()
        val fingers = Offset(200f, 300f)
        zoom.apply(2f, Offset.Zero, fingers, width, height)
        assertEquals(2f, zoom.scale)
        val landed = zoom.onScreen(Offset(200f, 300f))
        assertEquals(fingers.x, landed.x, 0.01f)
        assertEquals(fingers.y, landed.y, 0.01f)
    }

    @Test
    fun aSecondPinchElsewhereKeepsItsOwnPointToo() {
        val zoom = PhotoZoom()
        zoom.apply(2f, Offset.Zero, Offset(200f, 300f), width, height)
        val fingers = Offset(700f, 1500f)
        val before = Offset(
            (fingers.x - width / 2f - zoom.offset.x) / zoom.scale + width / 2f,
            (fingers.y - height / 2f - zoom.offset.y) / zoom.scale + height / 2f,
        )
        zoom.apply(1.5f, Offset.Zero, fingers, width, height)
        val landed = zoom.onScreen(before)
        assertEquals(fingers.x, landed.x, 0.01f)
        assertEquals(fingers.y, landed.y, 0.01f)
    }

    @Test
    fun aDoubleTapZoomsInOnTheTapAndBackOut() {
        val zoom = PhotoZoom()
        val tap = Offset(100f, 100f)
        zoom.toggle(tap, width, height)
        val landed = zoom.onScreen(tap)
        assertEquals(tap.x, landed.x, 0.01f)
        assertEquals(tap.y, landed.y, 0.01f)
        zoom.toggle(tap, width, height)
        assertEquals(1f, zoom.scale)
        assertEquals(Offset.Zero, zoom.offset)
    }

    /** The event after a lift has no finger that was down before, so no centroid at all. */
    @Test
    fun anEventWithoutACentroidNeverPoisonsTheOffset() {
        val zoom = PhotoZoom()
        zoom.toggle(Offset(100f, 100f), width, height)
        val before = zoom.offset
        zoom.apply(1f, Offset.Zero, Offset.Unspecified, width, height)
        assertEquals(before, zoom.offset)
        assertEquals(2.5f, zoom.scale)
    }

    @Test
    fun thePictureNeverLeavesTheScreen() {
        val zoom = PhotoZoom()
        zoom.apply(2f, Offset(10_000f, -10_000f), Offset(500f, 1000f), width, height)
        assertEquals(width / 2f, zoom.offset.x, 0.01f)
        assertEquals(-height / 2f, zoom.offset.y, 0.01f)
    }
}
