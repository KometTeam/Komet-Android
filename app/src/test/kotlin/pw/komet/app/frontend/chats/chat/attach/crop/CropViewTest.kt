package pw.komet.app.frontend.chats.chat.attach.crop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import org.junit.Assert.assertEquals
import org.junit.Test
import pw.komet.app.data.media.crop.CropGeometry

class CropViewTest {
    private val imageWidth = 4000f
    private val imageHeight = 3000f
    private val viewport = Size(1080f, 1800f)
    private val geometry = CropGeometry(
        sourceWidth = imageWidth,
        sourceHeight = imageHeight,
        quarterTurns = 1,
        flipH = true,
        straightenDeg = 7f,
    )
    private val fitted = geometry.fittedRect(viewport.width, viewport.height).toRect()
    private val crop = Rect(
        left = fitted.left + fitted.width * 0.1f,
        top = fitted.top + fitted.height * 0.3f,
        right = fitted.left + fitted.width * 0.6f,
        bottom = fitted.top + fitted.height * 0.7f,
    )
    private val unzoomed = CropView(1f, Offset(viewport.width / 2f, viewport.height / 2f))

    @Test
    fun whatIsUnderTheFrameStaysUnderItWhenTheViewZoomsIn() {
        val zoomed = CropView.fit(crop, viewport)
        val shownFrame = zoomed.rect(crop, viewport)
        val matrix = zoomed.pictureMatrix(geometry, crop, viewport, imageWidth, imageHeight)

        listOf(
            crop.topLeft to shownFrame.topLeft,
            crop.bottomRight to shownFrame.bottomRight,
            crop.center to shownFrame.center,
        ).forEach { (logical, shown) ->
            assertClose(shown, matrix.map(pictureAt(logical)))
        }
    }

    @Test
    fun theZoomedFrameIsCentredAndFillsNineTenthsOfTheViewport() {
        val shownFrame = CropView.fit(crop, viewport).rect(crop, viewport)

        assertClose(Offset(viewport.width / 2f, viewport.height / 2f), shownFrame.center)
        assertEquals(
            viewport.width * CropGeometry.MARGIN,
            maxOf(shownFrame.width, shownFrame.height * viewport.width / viewport.height),
            0.5f,
        )
    }

    private fun pictureAt(logical: Offset): Offset {
        val inverse = Matrix(unzoomed.pictureMatrix(geometry, crop, viewport, imageWidth, imageHeight).values.copyOf())
        inverse.invert()
        return inverse.map(logical)
    }

    private fun assertClose(expected: Offset, actual: Offset) {
        assertEquals(expected.x, actual.x, 0.5f)
        assertEquals(expected.y, actual.y, 0.5f)
    }
}
