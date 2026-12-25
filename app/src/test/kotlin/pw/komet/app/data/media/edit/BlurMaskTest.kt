package pw.komet.app.data.media.edit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class BlurMaskTest {
    private val width = 400f
    private val height = 600f

    @Test
    fun theLinearStopsStayInOrderNearAnEdge() {
        val stops = BlurMask(BlurMode.Linear, centerY = 0.1f, inner = 0.18f, outer = 0.34f).linearStops()

        assertArrayEquals(floatArrayOf(0f, 0f, 0.28f, 0.44f), stops, 0.0001f)
    }

    @Test
    fun radialRingsAreMeasuredAgainstTheShortestSide() {
        val mask = BlurMask(BlurMode.Radial, inner = 0.2f, outer = 0.4f)

        assertEquals(0.5f, mask.radialInnerStop(), 0.0001f)
        assertEquals(BlurMask.HANDLE_INNER, mask.handleAt(200f + 80f, 300f, width, height))
        assertEquals(BlurMask.HANDLE_OUTER, mask.handleAt(200f, 300f + 165f, width, height))
        assertEquals(BlurMask.HANDLE_CENTER, mask.handleAt(200f + 10f, 300f, width, height))
    }

    @Test
    fun linearBandsAreMeasuredAgainstTheHeightAlone() {
        val mask = BlurMask(BlurMode.Linear, inner = 0.1f, outer = 0.3f)

        assertEquals(BlurMask.HANDLE_INNER, mask.handleAt(0f, 300f - 60f, width, height))
        assertEquals(BlurMask.HANDLE_OUTER, mask.handleAt(390f, 300f + 180f, width, height))
    }

    @Test
    fun theRingsNeverCrossAndTheCentreStaysOnThePicture() {
        val mask = BlurMask(BlurMode.Radial, inner = 0.2f, outer = 0.4f)

        assertEquals(0.4f, mask.dragged(BlurMask.HANDLE_INNER, 200f + 390f, 300f, 0f, 0f, width, height).inner, 0.0001f)
        assertEquals(0.02f, mask.dragged(BlurMask.HANDLE_INNER, 200f, 300f, 0f, 0f, width, height).inner, 0.0001f)
        assertEquals(0.2f, mask.dragged(BlurMask.HANDLE_OUTER, 200f, 300f, 0f, 0f, width, height).outer, 0.0001f)
        assertEquals(1.6f, mask.dragged(BlurMask.HANDLE_OUTER, 5000f, 300f, 0f, 0f, width, height).outer, 0.0001f)

        val moved = mask.dragged(BlurMask.HANDLE_CENTER, 0f, 0f, 100f, -900f, width, height)
        assertEquals(0.75f, moved.centerX, 0.0001f)
        assertEquals(0f, moved.centerY, 0.0001f)
    }
}
