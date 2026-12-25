package pw.komet.app.frontend.chats.chat.attach.video

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.video.VideoSize
import pw.komet.app.frontend.chats.chat.attach.edit.DrawTool
import pw.komet.app.frontend.chats.chat.attach.edit.StrokeMark

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoOverlayTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val output = VideoSize(400, 200)

    @Test
    fun nothingToLayOverMeansNoOverlay() {
        assertNull(VideoOverlay.bake(context, VideoEdit(muted = true), output))
    }

    @Test
    fun theDrawingIsScaledFromItsCanvasOntoTheOutput() {
        val stroke = StrokeMark(listOf(Offset(10f, 25f), Offset(40f, 25f)), Color.Red, 4f, DrawTool.Pen)
        val edit = VideoEdit(marks = listOf(stroke), marksCanvas = Size(100f, 50f))

        val overlay = VideoOverlay.bake(context, edit, output)!!

        assertEquals(400, overlay.width)
        val onStroke = overlay.getPixel(100, 100)
        assertEquals(255, onStroke ushr 24)
        assertTrue((onStroke shr 16 and 0xFF) > 200)
        assertEquals(0, overlay.getPixel(300, 100) ushr 24)
        assertEquals(0, overlay.getPixel(100, 150) ushr 24)
    }

    @Test
    fun theVignetteDarkensOnlyTheEdges() {
        val overlay = VideoOverlay.bake(context, VideoEdit(adjust = ColorAdjust(vignette = 1f)), output)!!

        assertEquals(0, overlay.getPixel(200, 100) ushr 24)
        assertTrue((overlay.getPixel(1, 1) ushr 24) > 100)
    }
}
