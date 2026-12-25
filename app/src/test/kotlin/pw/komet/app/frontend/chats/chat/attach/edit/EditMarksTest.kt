package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditMarksTest {
    private val box = Size(100f, 40f)
    private val upright = TextMark(1, "hi", Offset(200f, 200f), Color.White, 34f)
    private val turned = upright.copy(rotation = (Math.PI / 2).toFloat())

    @Test
    fun theTextBoxIsTheLayoutWithTheOriginalsPadding() {
        assertEquals(Size(132f, 64f), textMarkBox(Size(100f, 40f)))
    }

    @Test
    fun aTurnedTextIsHitAlongItsOwnAxis() {
        assertTrue(textMarkContains(upright, box, Offset(245f, 200f)))
        assertFalse(textMarkContains(upright, box, Offset(200f, 245f)))

        assertTrue(textMarkContains(turned, box, Offset(200f, 245f)))
        assertFalse(textMarkContains(turned, box, Offset(245f, 200f)))
    }

    @Test
    fun theGripsTurnWithTheText() {
        val (left, right) = textMarkHandles(turned, box)

        assertEquals(200f, left.x, 0.01f)
        assertEquals(150f, left.y, 0.01f)
        assertEquals(200f, right.x, 0.01f)
        assertEquals(250f, right.y, 0.01f)
        assertTrue(textMarkNearHandle(turned, box, Offset(210f, 255f)))
        assertFalse(textMarkNearHandle(turned, box, Offset(250f, 200f)))
    }

    @Test
    fun aResizeNeverLeavesTheOriginalsFontRange() {
        val grip = TextResize.grab(upright, Offset(250f, 200f))

        assertEquals(200f, grip.applyTo(upright, Offset(5000f, 200f)).fontSize, 0.01f)
        assertEquals(10f, grip.applyTo(upright, Offset(201f, 200f)).fontSize, 0.01f)
    }
}
