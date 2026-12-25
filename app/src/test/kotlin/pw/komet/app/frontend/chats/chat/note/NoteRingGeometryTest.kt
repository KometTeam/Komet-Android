package pw.komet.app.frontend.chats.chat.note

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class NoteRingGeometryTest {
    private val ring = NoteRingGeometry(extent = 200f, knobRadius = 7f, density = 1f)

    @Test
    fun `the ring starts at twelve o'clock and runs clockwise`() {
        assertEquals(0f, ring.progressAt(Offset(100f, 0f)), 1e-4f)
        assertEquals(0.25f, ring.progressAt(Offset(200f, 100f)), 1e-4f)
        assertEquals(0.5f, ring.progressAt(Offset(100f, 200f)), 1e-4f)
        assertEquals(0.75f, ring.progressAt(Offset(0f, 100f)), 1e-4f)
    }

    @Test
    fun `the knob sits on the ring, inside the circle`() {
        val top = ring.knobCenter(0f)
        assertEquals(100f, top.x, 1e-3f)
        assertEquals(100f - ring.radius, top.y, 1e-3f)
        assertEquals(92f, ring.radius, 1e-3f)
    }

    @Test
    fun `crossing twelve o'clock is a small step, not a lap`() {
        val justBefore = (-PI / 2 - 0.1).toFloat()
        val justAfter = (3 * PI / 2 + 0.1 - 2 * PI).toFloat()

        assertEquals(0.2f, NoteRingGeometry.angleDelta(justBefore, justAfter), 1e-4f)
        assertEquals(-0.2f, NoteRingGeometry.angleDelta(justAfter, justBefore), 1e-4f)
        assertEquals(0.1f, NoteRingGeometry.angleDelta((PI - 0.05).toFloat(), (-PI + 0.05).toFloat()), 1e-4f)
    }

    @Test
    fun `a drag never runs past either end`() {
        assertEquals(1f, ring.advance(0.95f, PI.toFloat()))
        assertEquals(0f, ring.advance(0.05f, -PI.toFloat()))
        assertEquals(0.5f, ring.advance(0.25f, (PI / 2).toFloat()), 1e-4f)
    }

    @Test
    fun `the ring takes a touch on its band or near the knob, the circle keeps the rest`() {
        assertTrue(ring.grabs(Offset(100f, 8f + 5f), progress = 0.5f))
        assertTrue(ring.grabs(ring.knobCenter(0.3f) + Offset(20f, 0f), progress = 0.3f))
        assertFalse(ring.grabs(Offset(100f, 100f), progress = 0f))
        assertFalse(ring.grabs(Offset(100f, 60f), progress = 0.5f))
    }
}
