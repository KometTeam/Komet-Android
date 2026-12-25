package pw.komet.app.frontend.chats.chat.attach.video

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.media.crop.CropState
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.video.VideoCrop
import pw.komet.app.data.media.video.VideoSize
import pw.komet.app.frontend.chats.chat.attach.edit.DrawTool
import pw.komet.app.frontend.chats.chat.attach.edit.StrokeMark

class VideoEditTest {
    private val opened = VideoEdit().withSource(12_000L)

    @Test
    fun anEditOnlyCountsOnceItChangesSomething() {
        assertEquals(12_000L, opened.endMs)
        assertFalse(opened.hasEdits)
        assertTrue(opened.copy(startMs = 500L).trimmed)
        assertTrue(opened.copy(endMs = 11_000L).trimmed)
        assertTrue(opened.copy(muted = true).hasEdits)
        assertTrue(opened.copy(adjust = ColorAdjust(vignette = 0.2f)).hasEdits)
        assertTrue(opened.copy(crop = VideoCrop(CropState(), 100f, 100f)).hasEdits)
        assertTrue(opened.copy(maxShortSide = 480).hasEdits)
        assertEquals(10_500L, opened.copy(startMs = 500L, endMs = 11_000L).durationMs)
    }

    @Test
    fun reopeningKeepsTheTrim() {
        val trimmed = VideoEdit(startMs = 1_000L, endMs = 5_000L)

        assertEquals(5_000L, trimmed.withSource(12_000L).endMs)
        assertEquals(12_000L, trimmed.withSource(12_000L).sourceDurationMs)
    }

    @Test
    fun marksOnlyShowOnceTheirCanvasIsKnown() {
        val stroke = StrokeMark(listOf(Offset(1f, 1f)), Color.Red, 4f, DrawTool.Pen)

        assertFalse(opened.copy(marks = listOf(stroke)).hasMarks)
        assertTrue(opened.copy(marks = listOf(stroke), marksCanvas = Size(100f, 50f)).hasMarks)
    }

    @Test
    fun anyChangeChangesTheSignature() {
        val output = VideoSize(1280, 720)
        val base = opened.copy(muted = true)

        assertEquals(base.signature(output), base.copy().signature(output))
        assertNotEquals(base.signature(output), base.copy(adjust = ColorAdjust(warmth = 0.1f)).signature(output))
        assertNotEquals(base.signature(output), base.signature(VideoSize(640, 360)))
    }
}
