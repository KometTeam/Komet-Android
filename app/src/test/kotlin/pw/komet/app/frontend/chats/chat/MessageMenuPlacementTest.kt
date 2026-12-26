package pw.komet.app.frontend.chats.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageMenuPlacementTest {
    private val area = Rect(10f, 100f, 1010f, 2000f)

    private fun place(bubble: Rect, menu: Float = 400f) = MessageMenuPlacement.of(
        bubble = bubble,
        area = area,
        tapPoint = bubble.center,
        pillWidth = 600f,
        pillHeight = 100f,
        menuWidth = 500f,
        menuHeight = menu,
        gap = 20f,
    )

    @Test
    fun reactionsGoAboveTheBubbleAndActionsUnderItOnItsSide() {
        val placement = place(Rect(700f, 800f, 1000f, 900f))
        assertFalse(placement.stacked)
        assertEquals(0f, placement.shift)
        assertEquals(680f, placement.pillTop)
        assertEquals(920f, placement.menuTop)
        assertEquals(400f, placement.pillLeft)
        assertEquals(500f, placement.menuLeft)
        assertEquals(20f, place(Rect(20f, 800f, 300f, 900f)).menuLeft)
    }

    @Test
    fun aBubbleNearAnEdgeIsMovedUntilEverythingFits() {
        val low = place(Rect(700f, 1700f, 1000f, 1800f))
        assertEquals(-220f, low.shift)
        assertEquals(2000f, low.menuTop + 400f)
        val high = place(Rect(700f, 120f, 1000f, 220f))
        assertEquals(100f, high.shift)
        assertEquals(area.top, high.pillTop)
    }

    @Test
    fun aTooTallBubbleStaysAndTheMenuOpensAtTheFinger() {
        val placement = MessageMenuPlacement.of(
            Rect(10f, 0f, 1000f, 1800f), area, Offset(300f, 600f), 600f, 100f, 500f, 400f, 20f,
        )
        assertTrue(placement.stacked)
        assertEquals(0f, placement.shift)
        assertEquals(600f, placement.pillTop)
        assertEquals(720f, placement.menuTop)
        assertEquals(300f, placement.menuLeft)
    }
}
