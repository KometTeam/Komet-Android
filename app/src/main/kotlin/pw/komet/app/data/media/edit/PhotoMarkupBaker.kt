package pw.komet.app.data.media.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.crop.PhotoCropBaker
import java.io.File
import androidx.compose.ui.graphics.Canvas as ComposeCanvas

/**
 * What the draw editor writes: the picture at its own resolution with the marks painted over
 * it at the scale the screen showed them.
 *
 * The marks are handed in as a painter rather than as data, because the editor and the bake
 * must draw them through exactly the same code — the original bakes with the very
 * `DrawingPainter` the canvas renders with.
 */
object PhotoMarkupBaker {
    private const val MAX_DIMENSION = 4096
    private const val JPEG_QUALITY = 90

    suspend fun bake(
        context: Context,
        source: Uri,
        boxWidth: Float,
        boxHeight: Float,
        paintMarks: (ComposeCanvas) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        if (boxWidth <= 0f || boxHeight <= 0f) return@withContext null
        val picture = PhotoCropBaker.decodeOriented(context, source, MAX_DIMENSION) ?: return@withContext null
        val output = runCatching {
            Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
        }.getOrNull()
        if (output == null) {
            picture.recycle()
            return@withContext null
        }
        try {
            Canvas(output).drawBitmap(picture, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            picture.recycle()
            val scale = output.width / boxWidth
            val canvas = ComposeCanvas(output.asImageBitmap())
            canvas.save()
            canvas.scale(scale, scale)
            paintMarks(canvas)
            canvas.restore()
            write(context, output)
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            if (!picture.isRecycled) picture.recycle()
            output.recycle()
        }
    }

    /** A text story uses the same marks and JPEG writer as an edited photo. */
    suspend fun story(
        context: Context,
        background: Int,
        canvasWidth: Float,
        paintMarks: (ComposeCanvas) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        if (canvasWidth <= 0f) return@withContext null
        val image = try {
            Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return@withContext null
        }
        try {
            image.eraseColor(background)
            val canvas = ComposeCanvas(image.asImageBitmap())
            val scale = image.width / canvasWidth
            canvas.scale(scale, scale)
            paintMarks(canvas)
            write(context, image)
        } finally {
            image.recycle()
        }
    }

    private fun write(context: Context, picture: Bitmap): File? {
        val file = PickedMediaStore.newEditedPhoto(context)
        val written = runCatching {
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        }.getOrDefault(false)
        if (!written) {
            file.delete()
            return null
        }
        return file
    }
}
