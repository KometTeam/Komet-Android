package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.media.edit.BlurMask
import pw.komet.app.data.media.edit.BlurMode
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.edit.CurvePoint
import pw.komet.app.data.media.edit.ToneCurve
import pw.komet.app.data.media.edit.ToneCurves

class AdjustEditorStateTest {
    private val state = AdjustEditorState()
    private val area = Size(200f, 100f)

    @Test
    fun anythingThatChangesThePictureEndsThePristineState() {
        assertTrue(state.pristine)

        state.pickBlur(BlurMode.Linear)
        assertFalse(state.pristine)

        state.pickBlur(BlurMode.Off)
        state.adjust = ColorAdjust(vignette = 0.1f)
        assertFalse(state.pristine)
    }

    @Test
    fun pressingAnEmptySpotAddsAPointThatFollowsTheFinger() {
        state.pressCurve(Offset(100f, 50f), area)
        state.dragCurve(Offset(60f, 20f), area)
        state.liftCurve()

        assertPoints(
            listOf(CurvePoint(0f, 0f), CurvePoint(0.3f, 0.8f), CurvePoint(1f, 1f)),
            state.curves.master.points,
        )
    }

    @Test
    fun pressingNearAnEndGrabsItInsteadOfAddingAPoint() {
        state.pressCurve(Offset(10f, 90f), area)
        state.dragCurve(Offset(80f, 60f), area)

        assertPoints(listOf(CurvePoint(0f, 0.4f), CurvePoint(1f, 1f)), state.curves.master.points)
    }

    @Test
    fun aDoubleTapRemovesAnInnerPointButNeverAnEnd() {
        state.pressCurve(Offset(100f, 50f), area)
        state.liftCurve()

        state.removeCurvePoint(Offset(0f, 100f), area)
        assertEquals(3, state.curves.master.points.size)

        state.removeCurvePoint(Offset(102f, 52f), area)
        assertEquals(ToneCurve(), state.curves.master)
    }

    @Test
    fun aCurveHoldsTenPointsAtMost() {
        val wide = Size(1000f, 100f)
        (1..12).forEach { step ->
            state.pressCurve(Offset(step * 60f, 50f), wide)
            state.liftCurve()
        }

        assertEquals(10, state.curves.master.points.size)
    }

    @Test
    fun eachChannelKeepsItsOwnCurve() {
        state.pickChannel(ToneCurves.CHANNEL_GREEN)
        state.pressCurve(Offset(100f, 20f), area)
        state.liftCurve()

        assertTrue(state.curves.master.identity)
        assertEquals(3, state.curves.green.points.size)
    }

    private fun assertPoints(expected: List<CurvePoint>, actual: List<CurvePoint>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (want, got) ->
            assertEquals(want.x, got.x, 0.0001f)
            assertEquals(want.y, got.y, 0.0001f)
        }
    }

    @Test
    fun theBlurHandlesAreReachedInDp() {
        state.pickBlur(BlurMode.Radial)
        val mask = state.mask
        val shortest = minOf(area.width, area.height)
        val onInner = Offset(100f + mask.inner * shortest, 50f)

        state.pressBlur(onInner, area)
        state.dragBlur(Offset(100f + 0.3f * shortest, 50f), Offset.Zero, area)

        assertEquals(0.3f, state.mask.inner, 0.0001f)
        assertEquals(BlurMask().outer, state.mask.outer, 0.0001f)
    }
}
