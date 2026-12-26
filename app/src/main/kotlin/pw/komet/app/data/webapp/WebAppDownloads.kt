package pw.komet.app.data.webapp

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.data.media.openHttp
import java.io.File
import java.net.HttpURLConnection
import kotlin.coroutines.cancellation.CancellationException
import pw.komet.app.core.net.declaredLength

/**
 * A mini app's download: the address a mini app names (https only) is fetched — at most
 * [LIMIT_BYTES] — into the cache and then put into the public Downloads (MediaStore from
 * Android 10; below it the caller has the user pick a place, [copyTo]).
 */
object WebAppDownloads {
    private const val LIMIT_BYTES = 200L * 1024 * 1024
    private const val TIMEOUT_MILLIS = 30_000

    fun safeName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().trimStart('.').take(120).ifEmpty { "file" }

    fun mimeOf(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"

    suspend fun fetch(context: Context, url: String, name: String): File? = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://", ignoreCase = true)) return@withContext null
        val directory = File(context.cacheDir, "webapp_downloads").apply { mkdirs() }
        val target = File(directory, "${System.nanoTime()}_${safeName(name)}")
        val connection = openHttp(url) ?: return@withContext null
        try {
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            if (connection.declaredLength > LIMIT_BYTES) return@withContext null
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > LIMIT_BYTES) error("too large")
                        output.write(buffer, 0, read)
                    }
                }
            }
            target.takeIf { it.length() > 0L }
        } catch (error: Exception) {
            target.delete()
            if (error is CancellationException) throw error
            null
        } finally {
            connection.disconnect()
        }
    }

    suspend fun saveToDownloads(context: Context, file: File, name: String): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName(name))
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        try {
            val output = resolver.openOutputStream(uri) ?: error("no output")
            output.use { stream -> file.inputStream().use { it.copyTo(stream) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            if (error is CancellationException) throw error
            false
        } finally {
            file.delete()
        }
    }

    suspend fun copyTo(context: Context, file: File, target: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val output = context.contentResolver.openOutputStream(target) ?: return@withContext false
            output.use { stream -> file.inputStream().use { it.copyTo(stream) } }
            true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            false
        } finally {
            file.delete()
        }
    }
}
