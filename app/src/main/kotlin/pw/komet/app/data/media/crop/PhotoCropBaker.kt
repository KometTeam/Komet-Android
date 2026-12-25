package pw.komet.app.data.media.crop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.data.media.PickedMediaStore
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Turns what the crop editor holds into a file the queue can send.
 *
 * The picture is drawn through the same transform the editor shows — the frame's own scale
 * undone, so the result comes out at the source's resolution rather than the screen's — and
 * written beside the staged picks, so an edit that is never sent is deleted with the rest.
 */
object PhotoCropBaker {
    /** The original caps a baked crop here; a phone camera easily exceeds it. */
    private const val MAX_DIMENSION = 4096
    private const val JPEG_QUALITY = 90

    suspend fun bake(
        context: Context,
        source: Uri,
        state: CropState,
        viewportWidth: Float,
        viewportHeight: Float,
    ): File? = withContext(Dispatchers.IO) {
        if (viewportWidth <= 0f || viewportHeight <= 0f) return@withContext null
        val picture = decodeOriented(context, source, MAX_DIMENSION) ?: return@withContext null
        try {
            val geometry = CropGeometry(
                sourceWidth = picture.width.toFloat(),
                sourceHeight = picture.height.toFloat(),
                quarterTurns = state.quarterTurns,
                flipH = state.flipH,
                straightenDeg = state.straightenDeg,
            )
            val crop = state.cropNorm.scaled(viewportWidth, viewportHeight)
            val base = geometry.baseScale(viewportWidth, viewportHeight)
            if (base <= 0f) return@withContext null
            val upscale = 1f / base
            val longest = max(crop.width * upscale, crop.height * upscale)
            val cap = if (longest > MAX_DIMENSION) MAX_DIMENSION / longest else 1f
            val effective = upscale * cap
            val width = (crop.width * effective).roundToInt()
            val height = (crop.height * effective).roundToInt()
            if (width <= 0 || height <= 0) return@withContext null

            val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            canvas.scale(effective, effective)
            canvas.translate(-crop.left, -crop.top)
            canvas.concat(sourceMatrix(geometry, viewportWidth, viewportHeight, crop, picture))
            canvas.drawBitmap(picture, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))

            val file = PickedMediaStore.newEditedPhoto(context)
            val written = runCatching {
                file.outputStream().use { output.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            }.getOrDefault(false)
            output.recycle()
            if (!written) {
                file.delete()
                return@withContext null
            }
            file
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            picture.recycle()
        }
    }

    private fun sourceMatrix(
        geometry: CropGeometry,
        viewportWidth: Float,
        viewportHeight: Float,
        crop: CropRect,
        picture: Bitmap,
    ): Matrix {
        val scale = geometry.scaleFor(viewportWidth, viewportHeight, crop)
        return Matrix().apply {
            postTranslate(-picture.width / 2f, -picture.height / 2f)
            postScale(scale, scale)
            postRotate(geometry.degrees)
            if (geometry.flipH) postScale(-1f, 1f)
            postTranslate(viewportWidth / 2f, viewportHeight / 2f)
        }
    }

    /**
     * The bytes as they are SEEN: a camera writes the pixels sideways and says so in EXIF,
     * and the editor and the baker have to agree with what the viewer was shown.
     */
    fun decodeOriented(context: Context, source: Uri, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        }
        val decoded = runCatching {
            context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull() ?: return null
        val degrees = runCatching {
            context.contentResolver.openInputStream(source)?.use { ExifInterface(it).rotationDegrees }
        }.getOrNull() ?: 0
        if (degrees == 0) return decoded
        val rotated = runCatching {
            Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.width,
                decoded.height,
                Matrix().apply { postRotate(degrees.toFloat()) },
                true,
            )
        }.getOrNull() ?: return decoded
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun sampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sample = 1
        while (max(width, height) / sample > maxDimension) sample *= 2
        return sample
    }
}
