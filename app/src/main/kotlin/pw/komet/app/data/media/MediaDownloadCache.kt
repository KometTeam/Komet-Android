package pw.komet.app.data.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AesCipherDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import kotlin.coroutines.coroutineContext
import pw.komet.app.core.net.declaredLength

/**
 * Media the chat plays from a local copy rather than a stream, as the original does: each
 * file is fetched once into `<cache>/<directory>/<id>.<extension>`, and every later play —
 * or replay offline — reads it from disk.
 *
 * A download goes into a `.part` file that is renamed only once it is complete, so an
 * interrupted one can never be taken for a playable file.
 *
 * The file is encrypted as it arrives ([MediaCipher], media3's counter-mode form under the
 * item's [cacheKey]), so it is played only through [mediaSourceFactory] with [item].
 */
@OptIn(UnstableApi::class)
open class MediaDownloadCache(context: Context, private val directoryName: String, private val extension: String) {
    private val context = context.applicationContext
    private val directory = File(context.cacheDir, directoryName)

    fun file(id: Long): File = File(directory, "$id.$extension")

    fun isCached(id: Long): Boolean = file(id).let { it.isFile && it.length() > 0 }

    /** The cached file of [id] as a player item; its cache key is what the file is decrypted by. */
    fun item(id: Long): MediaItem = MediaItem.Builder()
        .setUri(Uri.fromFile(file(id)))
        .setCustomCacheKey(cacheKey(id))
        .build()

    /** A source factory that decrypts what [item] points at. */
    fun mediaSourceFactory(): MediaSource.Factory {
        val key = MediaCipher.key(context)
        return ProgressiveMediaSource.Factory { AesCipherDataSource(key, FileDataSource()) }
    }

    private fun cacheKey(id: Long) = "$directoryName:$id"

    /** Answers the cached file, fetching it first when there is none; null when that failed. */
    suspend fun fetch(id: Long, url: String, onProgress: (Float) -> Unit = {}): File? =
        withContext(Dispatchers.IO) {
            val target = file(id)
            val cipher = MediaCipher.streamCipher(context, cacheKey(id))
            if (isCached(id)) return@withContext target
            directory.mkdirs()
            val part = File(directory, "$id.$extension.part")
            val connection = openHttp(url) ?: return@withContext null
            try {
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                val total = connection.declaredLength
                var received = 0L
                connection.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            cipher.updateInPlace(buffer, 0, read)
                            output.write(buffer, 0, read)
                            received += read
                            if (received > MAX_BYTES) return@withContext null
                            if (total > 0) onProgress((received.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                if (received == 0L || !part.renameTo(target)) return@withContext null
                target
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            } finally {
                connection.disconnect()
                if (part.exists()) part.delete()
            }
        }

    private companion object {
        const val BUFFER_SIZE = 16 * 1024

        /** A voice or a round note is a few megabytes; a stream that never ends must not fill the disk. */
        const val MAX_BYTES = 256L * 1024 * 1024
        const val TIMEOUT_MILLIS = 20_000
    }
}

/** `<cache>/voice/<audioId>.ogg`. */
class VoiceCache(context: Context) : MediaDownloadCache(context, "voice", "ogg")

/** `<cache>/notes/<videoId>.mp4`: a round note is played whole from disk, looping. */
class VideoNoteCache(context: Context) : MediaDownloadCache(context, "notes", "mp4")
