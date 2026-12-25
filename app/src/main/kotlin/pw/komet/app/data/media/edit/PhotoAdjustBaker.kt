package pw.komet.app.data.media.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.crop.PhotoCropBaker
import java.io.File
import kotlin.math.min

/**
 * What the adjust editor writes: curves, then the colour matrix, then the blur under its
 * mask, then the vignette — the order the original bakes in.
 *
 * Curves and the matrix are applied to the pixels band by band, so a 12-megapixel photo is
 * never held twice: the blurred layer is a small copy drawn back over the sharp one through
 * its own mask, which is also why no full-size layer is needed for the blur.
 */
object PhotoAdjustBaker {
    private const val MAX_DIMENSION = 4096
    private const val JPEG_QUALITY = 90
    private const val BAND_ROWS = 256

    /** The blur the original bakes with: a fiftieth of the width, not the preview's 16. */
    const val BLUR_SIGMA_RATIO = 0.02f

    suspend fun bake(
        context: Context,
        source: Uri,
        adjust: ColorAdjust,
        mask: BlurMask,
        curves: ToneCurves,
    ): File? = withContext(Dispatchers.IO) {
        val picture = PhotoCropBaker.decodeOriented(context, source, MAX_DIMENSION) ?: return@withContext null
        val width = picture.width
        val height = picture.height
        if (width <= 0 || height <= 0) {
            picture.recycle()
            return@withContext null
        }
        val output = runCatching { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }.getOrNull()
        if (output == null) {
            picture.recycle()
            return@withContext null
        }
        try {
            transferPixels(picture, output, adjust, curves)
            picture.recycle()
            val canvas = Canvas(output)
            paintBlur(canvas, output, mask)
            paintVignette(canvas, width, height, adjust)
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

    private fun transferPixels(source: Bitmap, target: Bitmap, adjust: ColorAdjust, curves: ToneCurves) {
        val width = source.width
        val height = source.height
        val luts = if (curves.identity) null else curves.tables()
        val matrix = if (adjust.colorPristine) null else adjust.matrix()
        val band = IntArray(width * min(BAND_ROWS, height))
        var top = 0
        while (top < height) {
            val rows = min(BAND_ROWS, height - top)
            val count = width * rows
            source.getPixels(band, 0, width, 0, top, width, rows)
            luts?.applyTo(band, 0, count)
            matrix?.let { applyColorMatrix(band, it, 0, count) }
            target.setPixels(band, 0, width, 0, top, width, rows)
            top += rows
        }
    }

    private fun paintBlur(canvas: Canvas, picture: Bitmap, mask: BlurMask) {
        if (!mask.enabled) return
        val width = picture.width
        val height = picture.height
        val blurred = PhotoBlur.blurredCopy(picture, width * BLUR_SIGMA_RATIO) ?: return
        val bitmapShader = BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(
                Matrix().apply {
                    setScale(width.toFloat() / blurred.width, height.toFloat() / blurred.height)
                },
            )
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = ComposeShader(
                bitmapShader,
                blurCoverShader(mask, width.toFloat(), height.toFloat()),
                PorterDuff.Mode.DST_IN,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        blurred.recycle()
    }

    /**
     * The mask the other way round: the original keeps the sharp picture where the gradient
     * is white, and here the blurred copy is laid over it where that gradient is clear.
     */
    private fun blurCoverShader(mask: BlurMask, width: Float, height: Float): Shader =
        if (mask.mode == BlurMode.Radial) {
            RadialGradient(
                mask.centerX * width,
                mask.centerY * height,
                (mask.outer * min(width, height)).coerceAtLeast(1f),
                intArrayOf(TRANSPARENT, TRANSPARENT, OPAQUE),
                floatArrayOf(0f, mask.radialInnerStop(), 1f),
                Shader.TileMode.CLAMP,
            )
        } else {
            LinearGradient(
                0f,
                0f,
                0f,
                height,
                intArrayOf(OPAQUE, TRANSPARENT, TRANSPARENT, OPAQUE),
                mask.linearStops(),
                Shader.TileMode.CLAMP,
            )
        }

    private fun paintVignette(canvas: Canvas, width: Int, height: Int, adjust: ColorAdjust) {
        val paint = vignettePaint(adjust, width.toFloat(), height.toFloat()) ?: return
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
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

    private const val TRANSPARENT = 0x00000000
    private const val OPAQUE = 0xFF000000.toInt()
}
