package pw.komet.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.min

/**
 * A picked picture made into an avatar: turned upright, cut to its centre square and kept
 * under [MAX_SIDE] px, as the original's `compressAvatarFile` (1024 px, ~900 KB JPEG).
 * Deviation: the original lets the square be placed in a crop editor first; here it is the
 * centre.
 */
object AvatarImage {
    private const val MAX_SIDE = 1024
    private const val QUALITY = 88
    const val MAX_SOURCE_BYTES = 8L * 1024 * 1024

    sealed interface Result {
        data class Ready(val file: File) : Result
        data object TooLarge : Result
        data object Failed : Result
    }

    fun prepare(context: Context, uri: Uri): Result {
        val resolver = context.contentResolver
        val size = runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull() ?: -1L
        if (size > MAX_SOURCE_BYTES) return Result.TooLarge
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val shortSide = min(bounds.outWidth, bounds.outHeight)
            if (shortSide <= 0) return Result.Failed
            var sample = 1
            while (shortSide / (sample * 2) >= MAX_SIDE) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return Result.Failed
            val rotation = resolver.openInputStream(uri)?.use {
                ExifInterface(it).rotationDegrees
            } ?: 0
            val side = min(decoded.width, decoded.height)
            val scale = min(1f, MAX_SIDE.toFloat() / side)
            val matrix = Matrix().apply {
                postScale(scale, scale)
                postRotate(rotation.toFloat())
            }
            val square = Bitmap.createBitmap(
                decoded,
                (decoded.width - side) / 2,
                (decoded.height - side) / 2,
                side,
                side,
                matrix,
                true,
            )
            if (square !== decoded) decoded.recycle()
            val out = File(context.cacheDir, "avatar-${System.nanoTime()}.jpg")
            out.outputStream().use { square.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            square.recycle()
            Result.Ready(out)
        }.getOrDefault(Result.Failed)
    }
}
