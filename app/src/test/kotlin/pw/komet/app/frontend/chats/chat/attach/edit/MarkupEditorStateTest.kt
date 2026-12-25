package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkupEditorStateTest {
    private val state = MarkupEditorState(boxOf = { TEXT_BOX }).apply { canvasSize = Size(300f, 400f) }

    @Test
    fun aStrokeKeepsOnlyPointsThatMovedFarEnough() {
        state.press(Offset(10f, 10f))
        state.move(Offset(10.5f, 10.5f))
        state.move(Offset(20f, 10f))
        state.move(Offset(30f, 10f))
        state.lift()

        val stroke = state.marks.single() as StrokeMark
        assertEquals(listOf(Offset(10f, 10f), Offset(20f, 10f), Offset(30f, 10f)), stroke.points)
        assertEquals(DrawTool.Pen, stroke.tool)
        assertEquals(DEFAULT_STROKE_WIDTH, stroke.width)
        assertNull(state.live)
    }

    @Test
    fun aShapeIsDrawnOnceAndATinyOneIsDropped() {
        state.pickShape(ShapeKind.Star)
        state.press(Offset(50f, 50f))
        state.move(Offset(52f, 51f))
        state.lift()

        assertTrue(state.marks.isEmpty())
        assertNull(state.shape)

        state.pickShape(ShapeKind.Arrow)
        state.press(Offset(50f, 50f))
        state.move(Offset(150f, 90f))
        state.lift()

        val arrow = state.marks.single() as ShapeMark
        assertEquals(ShapeKind.Arrow, arrow.kind)
        assertEquals(Offset(150f, 90f), arrow.end)
        assertNull(state.shape)
    }

    @Test
    fun newTextIsCentredSelectedAndDraggedByItsBody() {
        state.openTab(EditTab.Text)
        state.addText("  hello  ")

        val added = state.selectedText!!
        assertEquals("hello", added.text)
        assertEquals(Offset(150f, 200f), added.position)

        state.press(Offset(160f, 205f))
        state.move(Offset(80f, 90f))
        state.lift()

        assertEquals(Offset(80f, 90f), state.selectedText!!.position)
    }

    @Test
    fun aGripResizesAndTurnsTheSelectedText() {
        state.openTab(EditTab.Text)
        state.addText("hi")
        val center = state.selectedText!!.position
        val grip = center + Offset(TEXT_BOX.width / 2f, 0f)

        state.press(grip)
        state.move(center + Offset(0f, TEXT_BOX.width))
        state.lift()

        val turned = state.selectedText!!
        assertEquals(DEFAULT_TEXT_SIZE * 2f, turned.fontSize, 0.01f)
        assertEquals((Math.PI / 2).toFloat(), turned.rotation, 0.001f)
        assertEquals(center, turned.position)
    }

    @Test
    fun aColourPickedOnTheTextTabRepaintsTheSelectedText() {
        state.openTab(EditTab.Text)
        state.addText("hi")

        state.pickColor(Color.Red)

        assertEquals(Color.Red, state.selectedText!!.color)

        state.openTab(EditTab.Draw)
        state.pickColor(Color.Green)
        state.openTab(EditTab.Text)

        assertEquals(Color.Red, state.selectedText!!.color)
    }

    @Test
    fun undoingTheSelectedTextDropsTheSelection() {
        state.openTab(EditTab.Text)
        state.addText("hi")

        state.undo()

        assertTrue(state.marks.isEmpty())
        assertNull(state.selectedText)
    }

    @Test
    fun aSelectionIsOnlyShownOnTheTextTab() {
        state.openTab(EditTab.Text)
        state.addText("hi")

        state.openTab(EditTab.Draw)
        assertNull(state.selectedText)

        state.openTab(EditTab.Text)
        assertEquals("hi", state.selectedText!!.text)
    }

    @Test
    fun marksTheEditorIsOpenedWithCanBeUndoneAndNewTextDoesNotReuseTheirIds() {
        val kept = TextMark(7, "kept", Offset(10f, 10f), Color.White, 20f)
        val reopened = MarkupEditorState(listOf(kept), boxOf = { TEXT_BOX }).apply { canvasSize = Size(300f, 400f) }

        reopened.openTab(EditTab.Text)
        reopened.addText("new")

        assertEquals(listOf(7L, 8L), reopened.marks.map { (it as TextMark).id })
        reopened.undo()
        reopened.undo()
        assertTrue(reopened.marks.isEmpty())
    }

    private companion object {
        val TEXT_BOX = Size(100f, 40f)
    }
}
