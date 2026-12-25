package pw.komet.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * The CDN refuses a photo over five megabytes, and a phone camera passes that easily, so a
 * picked image is re-encoded before it goes up: rotated upright, scaled to fit 2560 and
 * squeezed until it fits, exactly as the original's `optimizePhotoForUpload` does.
 *
 * The result is always a file: the uploader streams from disk and never holds the image.
 */
object PhotoOptimizer {
    const val UPLOAD_LIMIT_BYTES = 5 * 1024 * 1024
    private const val MAX_DIMENSION = 2560
    private const val JPEG_QUALITY = 85
    private const val TARGET_BYTES = 4700 * 1024
    private const val MIN_QUALITY = 40
    private const val MEMORY_RETRIES = 2

    suspend fun prepare(context: Context, source: Uri, into: File): File =
        withContext(Dispatchers.IO) {
            val upright = decodeUpright(context, source)
            try {
                into.writeBytes(compress(upright))
            } finally {
                upright.recycle()
            }
            into
        }

    /**
     * The original's `reencodeAsPng` before a photo is encrypted: the pixels, upright, as a
     * PNG — a JPEG re-encoded on the far side would not match byte for byte. Deviation: scaled
     * to fit 2560 like any photo, where the original keeps the full size, because a 12 MP PNG
     * outgrows the 32 MB the receiving side decrypts by itself.
     */
    suspend fun uprightPng(context: Context, source: Uri): ByteArray =
        withContext(Dispatchers.IO) {
            val upright = decodeUpright(context, source)
            try {
                ByteArrayOutputStream().also { upright.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            } finally {
                upright.recycle()
            }
        }

    /**
     * The picture upright and within 2560. Sampling only halves, so a photo just under 5120 px
     * is decoded whole — about 78 MB of pixels — before it is scaled, and a phone short of memory
     * cannot hold that: when it cannot, the photo is decoded at half the size again and again
     * rather than the send dying with the process.
     */
    private fun decodeUpright(context: Context, source: Uri): Bitmap {
        val bounds = decodeBounds(context, source)
        var sample = sampleSize(bounds.outWidth, bounds.outHeight)
        repeat(MEMORY_RETRIES) {
            try {
                return decodeUpright(context, source, sample)
            } catch (_: OutOfMemoryError) {
                sample *= 2
            }
        }
        return decodeUpright(context, source, sample)
    }

    private fun decodeUpright(context: Context, source: Uri, sample: Int): Bitmap {
        val bitmap = decodeScaled(context, source, sample) ?: throw MediaException.Unreadable
        val upright = try {
            applyOrientation(context, source, bitmap)
        } catch (error: OutOfMemoryError) {
            bitmap.recycle()
            throw error
        }
        if (upright !== bitmap) bitmap.recycle()
        return upright
    }

    /**
     * Only the header is read here, so [BitmapFactory.decodeStream] answers null by design
     * and says nothing about success — whether the file opened is the question, and the
     * size it wrote into [BitmapFactory.Options] is the answer.
     */
    private fun decodeBounds(context: Context, source: Uri): BitmapFactory.Options {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val stream = context.contentResolver.openInputStream(source)
            ?: throw MediaException.Unreadable
        stream.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) throw MediaException.Unreadable
        return options
    }

    /**
     * Sampling happens while decoding: a 108 MP photo must never become a full-size bitmap
     * on the way to a 2560px one.
     */
    private fun decodeScaled(
        context: Context,
        source: Uri,
        sample: Int,
    ): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val stream = context.contentResolver.openInputStream(source) ?: return null
        val decoded = stream.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val longest = maxOf(decoded.width, decoded.height)
        if (longest <= MAX_DIMENSION) return decoded
        val scale = MAX_DIMENSION.toFloat() / longest
        val scaled = try {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } catch (error: OutOfMemoryError) {
            decoded.recycle()
            throw error
        }
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= MAX_DIMENSION) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    private fun applyOrientation(context: Context, source: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(source)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun compress(bitmap: Bitmap): ByteArray {
        var quality = JPEG_QUALITY
        var encoded = encode(bitmap, quality)
        while (encoded.size > TARGET_BYTES && quality > MIN_QUALITY) {
            quality -= 10
            encoded = encode(bitmap, quality)
        }
        return encoded
    }

    private fun encode(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }
}
