package pw.komet.app.frontend.chats.chat.attach.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import pw.komet.app.data.media.edit.PhotoMarkupBaker
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkupBakeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val painter = MarkupPainter { error("no text in this picture") }
    private val box = Size(100f, 100f)

    @Test
    fun aStrokeLandsWhereItWasDrawnAndTheEraserOnlyTakesTheInk() {
        val marks = listOf(
            StrokeMark(listOf(Offset(10f, 50f), Offset(90f, 50f)), Color.Red, 10f, DrawTool.Pen),
            StrokeMark(listOf(Offset(45f, 50f), Offset(55f, 50f)), Color.White, 20f, DrawTool.Eraser),
        )

        val file = runBlocking {
            PhotoMarkupBaker.bake(context, whitePicture(400), box.width, box.height) { canvas ->
                painter.paint(canvas, box, marks)
            }
        }
        val baked = BitmapFactory.decodeFile(requireNotNull(file).path)

        assertTrue(isRed(baked.getPixel(80, 200)))
        assertTrue(isRed(baked.getPixel(320, 200)))
        assertTrue(isWhite(baked.getPixel(200, 200)))
        assertTrue(isWhite(baked.getPixel(80, 100)))
    }

    private fun whitePicture(side: Int): Uri {
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
        val file = File(context.cacheDir, "white-${System.nanoTime()}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }

    private fun isRed(pixel: Int) =
        (pixel shr 16 and 0xFF) > 200 && (pixel shr 8 and 0xFF) < 60 && (pixel and 0xFF) < 60

    private fun isWhite(pixel: Int) =
        (pixel shr 16 and 0xFF) > 230 && (pixel shr 8 and 0xFF) > 230 && (pixel and 0xFF) > 230
}
