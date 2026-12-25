package pw.komet.app.frontend.chats.chat.attach.video

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import pw.komet.app.data.media.crop.CropRect
import pw.komet.app.data.media.video.VideoGeometry

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoStillTest {
    private val geometry = VideoGeometry(
        sourceWidth = 1920f,
        sourceHeight = 1080f,
        phi = (-Math.PI / 2 + 0.1).toFloat(),
        flipH = true,
        cropNorm = CropRect(0.1f, 0.2f, 0.7f, 0.9f),
    )
    private val corners = listOf(0f to 0f, 1920f to 0f, 1920f to 1080f, 700f to 300f)

    @Test
    fun theStillIsPlacedExactlyAsTheGeometrySays() {
        val matrix = geometry.outputMatrix()

        corners.forEach { (x, y) ->
            val expected = geometry.mapToOutput(x, y)
            val actual = matrix.map(Offset(x, y))
            assertEquals(expected.first, actual.x, 0.5f)
            assertEquals(expected.second, actual.y, 0.5f)
        }
    }

    @Test
    fun thePlayingVideoIsPlacedTheSameWayOnAStretchedTexture() {
        val viewWidth = 300f
        val viewHeight = viewWidth * geometry.naturalHeight / geometry.naturalWidth
        val matrix = geometry.textureMatrix(viewWidth, viewHeight)

        corners.forEach { (x, y) ->
            val stretched = floatArrayOf(x * viewWidth / 1920f, y * viewHeight / 1080f)
            matrix.mapPoints(stretched)
            val (outX, outY) = geometry.mapToOutput(x, y)
            assertEquals(outX * viewWidth / geometry.naturalWidth, stretched[0], 0.5f)
            assertEquals(outY * viewHeight / geometry.naturalHeight, stretched[1], 0.5f)
        }
    }
}
