package pw.komet.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.MediaStore
import android.util.Size
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import androidx.annotation.RequiresApi

/**
 * What a grid cell asks for. A type of its own rather than the bare [Uri] so that this
 * loader applies to gallery tiles only — everywhere else a content address should still be
 * decoded at full size.
 */
data class GalleryThumbnail(val id: Long, val uri: Uri, val isVideo: Boolean)

/**
 * Reads the thumbnail MediaProvider already has instead of decoding the original.
 *
 * Coil decodes a photo from its full-resolution file on every cache miss, and on a video it
 * fails outright — raw MP4 bytes reach the bitmap decoder, which answers null, and the cell
 * shows the error drawable with nothing thrown. One fetcher covers both kinds and adds no
 * dependency.
 */
class GalleryThumbnailFetcher(
    private val context: Context,
    private val data: GalleryThumbnail,
    private val options: Options,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bitmap = withContext(Dispatchers.IO) { load() }
        return DrawableResult(
            drawable = BitmapDrawable(context.resources, bitmap),
            isSampled = true,
            dataSource = DataSource.DISK,
        )
    }

    private suspend fun load(): Bitmap =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) modern() else legacy()

    /**
     * `loadThumbnail` blocks and throws, and a fast scroll would otherwise queue a decode
     * per cell it flew past, so the request is cancelled with the coroutine.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun modern(): Bitmap = suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        try {
            val size = Size(PIXEL_SIZE, PIXEL_SIZE)
            continuation.resume(context.contentResolver.loadThumbnail(data.uri, size, signal))
        } catch (error: Throwable) {
            continuation.resumeIfActive(error)
        }
    }

    @Suppress("DEPRECATION")
    private fun legacy(): Bitmap {
        val resolver = context.contentResolver
        val bitmap = if (data.isVideo) {
            MediaStore.Video.Thumbnails.getThumbnail(
                resolver,
                data.id,
                MediaStore.Video.Thumbnails.MINI_KIND,
                null,
            )
        } else {
            MediaStore.Images.Thumbnails.getThumbnail(
                resolver,
                data.id,
                MediaStore.Images.Thumbnails.MINI_KIND,
                null,
            )
        }
        return bitmap ?: throw NoSuchElementException("no thumbnail for ${data.uri}")
    }

    private fun <T> CancellableContinuation<T>.resumeIfActive(error: Throwable) {
        if (isActive) resumeWithException(error)
    }

    class Factory(private val context: Context) : Fetcher.Factory<GalleryThumbnail> {
        override fun create(data: GalleryThumbnail, options: Options, imageLoader: ImageLoader) =
            GalleryThumbnailFetcher(context, data, options)
    }

    private companion object {
        /** The original asks the platform for 320px tiles. */
        const val PIXEL_SIZE = 320
    }
}

/**
 * Coil builds no memory-cache key for a model it has no [Keyer] for, so without this every
 * tile that scrolls off is decoded again when it comes back.
 */
class GalleryThumbnailKeyer : Keyer<GalleryThumbnail> {
    override fun key(data: GalleryThumbnail, options: Options): String = "gallery-thumb:${data.id}"
}

/** One loader for the whole grid, so its memory cache is shared across sheet openings. */
object GalleryImageLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader = instance ?: synchronized(this) {
        instance ?: build(context.applicationContext).also { instance = it }
    }

    private fun build(context: Context): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(GalleryThumbnailFetcher.Factory(context))
            add(GalleryThumbnailKeyer())
        }
        .diskCache(null)
        .build()
}
