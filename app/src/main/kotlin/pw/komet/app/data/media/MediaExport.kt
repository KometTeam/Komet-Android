package pw.komet.app.data.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import okio.buffer
import okio.sink
import java.net.HttpURLConnection

/**
 * Media leaving the app: the port of the original's `media_saver.dart` and `save_file_as.dart`.
 * A file is prepared first — a photo from the image cache when it is there, a video through
 * [VideoStreamCache] — and only then handed to the gallery or to a place the user picked, so
 * a failed download never leaves an empty file behind.
 */
object MediaExport {
    private const val DIRECTORY = "export"
    private const val ALBUM = "Komet"
    private const val TIMEOUT_MILLIS = 20_000

    /** The photo as a file, from the image cache under [cacheKey] or fetched from [url]. */
    @OptIn(ExperimentalCoilApi::class)
    suspend fun photoFile(context: Context, url: String, cacheKey: String?, destination: File? = null): File? = withContext(Dispatchers.IO) {
        val target = destination ?: exportFile(context, "photo.jpg")
        val diskCache = context.imageLoader.diskCache
        if (cacheKey != null && diskCache != null) {
            val copied = try {
                diskCache.openSnapshot(cacheKey)?.use { snapshot ->
                    diskCache.fileSystem.source(snapshot.data).use { source -> target.sink().buffer().use { it.writeAll(source) } }
                    true
                } ?: false
            } catch (failed: IOException) {
                target.delete()
                false
            }
            if (copied) return@withContext target
        }
        if (download(url, target)) target else null
    }

    suspend fun videoFile(context: Context, url: String, videoId: String?, quality: String?): File? {
        val target = withContext(Dispatchers.IO) { exportFile(context, "video.mp4") }
        return if (VideoStreamCache.export(context, url, videoId, quality, target)) target else null
    }

    /**
     * Into the shared gallery, in a "Komet" album: through MediaStore from Android 10, which
     * needs no permission; below it, a file in the public pictures or movies directory that the
     * scanner is told about — the caller holds WRITE_EXTERNAL_STORAGE there.
     */
    suspend fun saveToGallery(
        context: Context, file: File, name: String, video: Boolean,
        mimeType: String = if (video) "video/mp4" else "image/jpeg",
        directory: String = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES,
    ): Boolean =
        withContext(Dispatchers.IO) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    insertIntoMediaStore(context, file, name, video, mimeType, directory)
                } else {
                    copyIntoPublicDirectory(context, file, name, directory)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                false
            }
        }

    /** Copies [file] into a document the user picked with "Save as…". */
    suspend fun copyTo(context: Context, file: File, target: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val output = context.contentResolver.openOutputStream(target) ?: return@withContext false
            output.use { stream -> file.inputStream().use { it.copyTo(stream) } }
            true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            false
        }
    }

    private suspend fun copyGalleryFile(file: File, output: OutputStream) {
        val context = currentCoroutineContext()
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                context.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
            }
        }
    }

    private suspend fun insertIntoMediaStore(
        context: Context, file: File, name: String, video: Boolean, mimeType: String, directory: String,
    ): Boolean {
        val resolver = context.contentResolver
        val collection = if (video) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$directory/$ALBUM")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(collection, values)
        } catch (rejected: IllegalArgumentException) {
            if (!video || directory != Environment.DIRECTORY_PICTURES) throw rejected
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM")
            resolver.insert(collection, values)
        } ?: return false
        return try {
            val output = resolver.openOutputStream(uri) ?: error("no output for $uri")
            output.use { copyGalleryFile(file, it) }
            currentCoroutineContext().ensureActive()
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0)
            true
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun copyIntoPublicDirectory(context: Context, file: File, name: String, directory: String): Boolean {
        val root = Environment.getExternalStoragePublicDirectory(directory)
        val album = File(root, ALBUM).apply { mkdirs() }
        val target = File(album, name)
        val partial = File.createTempFile(".komet-", ".part", album)
        try {
            partial.outputStream().use { copyGalleryFile(file, it) }
            currentCoroutineContext().ensureActive()
            if (!partial.renameTo(target)) return false
        } finally {
            partial.delete()
        }
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), null, null)
        return true
    }

    internal fun exportDirectory(context: Context): File = File(context.cacheDir, DIRECTORY).apply { mkdirs() }

    private fun exportFile(context: Context, name: String) = File(exportDirectory(context), name)

    private fun download(url: String, target: File): Boolean {
        val connection = openHttp(url) ?: return false
        return try {
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return false
            connection.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
            target.length() > 0L
        } catch (_: Exception) {
            target.delete()
            false
        } finally {
            connection.disconnect()
        }
    }
}
