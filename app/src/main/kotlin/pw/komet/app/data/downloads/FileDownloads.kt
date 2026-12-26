package pw.komet.app.data.downloads

import pw.komet.app.data.media.openHttp
import pw.komet.app.core.coroutines.surviving
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AesFlushingCipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.core.coroutines.AppScope
import pw.komet.app.data.media.MediaCipher
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import kotlin.coroutines.coroutineContext
import pw.komet.app.core.net.declaredLength

/** One file a message carries, and where it came from — what the history keeps of a download. */
data class FileDownloadRequest(
    val accountId: Long,
    val fileId: Long,
    val name: String,
    val size: Long,
    val chatId: Long,
    val messageId: String,
    val messageTime: Long,
    val sourceName: String,
    /** FILE_DOWNLOAD (88) for this message; asked only when the file is not on the device yet. */
    val resolveUrl: suspend () -> String?,
)

enum class OpenResult { Opened, Shared, DownloadFailed, Failed }

/**
 * The original's `openCachedFile` and `MediaDownloadProgress`: a file is downloaded INTO the app
 * (`<files>/downloads/<fileId>`), with its progress shown on its bubble, recorded in
 * [DownloadHistory], and then opened by whatever app handles its type — or, when none does,
 * offered to share, as the original's `shareUnopenableFile`. A file already here opens at once.
 *
 * Downloads run on the app scope, so leaving the chat does not stop one, and a second tap on a
 * file already coming is ignored. What is stored is encrypted with [MediaCipher] like every
 * other media cache (deviation: the original keeps files in the clear); another app can only
 * read a plain file, so opening writes a decrypted copy to `<cache>/open`, which the storage
 * janitor counts with the files and clears with them.
 */
object FileDownloads {
    const val DIRECTORY = "downloads"
    const val OPEN_DIRECTORY = "open"
    private const val BUFFER_SIZE = 64 * 1024
    private const val TIMEOUT_MILLIS = 20_000
    private val inFlight = ConcurrentHashMap<Long, Deferred<Boolean>>()

    /** fileId → 0..1 while it downloads. */
    val progress = mutableStateMapOf<Long, Float>()

    /** How many files the user asked for are coming now; the chat list shows its button meanwhile. */
    var active by mutableIntStateOf(0)
        private set

    /** Bumped whenever a file arrives or goes, so bubbles look at the disk again. */
    var revision by mutableIntStateOf(0)
        private set

    fun file(context: Context, fileId: Long): File = File(File(context.filesDir, DIRECTORY), fileId.toString())

    fun isDownloaded(context: Context, fileId: Long): Boolean = file(context, fileId).let { it.isFile && it.length() > 0 }

    internal fun changed() {
        revision++
    }

    /**
     * Opens [request]'s file, fetching it first when it is not here; [onResult] hears how it
     * ended, on the main thread, even after the screen that asked is gone.
     */
    fun open(context: Context, request: FileDownloadRequest, onResult: (OpenResult) -> Unit) {
        val app = context.applicationContext
        if (request.fileId in progress) return
        AppScope.launch(Dispatchers.Main) {
            if (!isDownloaded(app, request.fileId)) {
                active++
                val fetched = try {
                    fetchOnce(app, request)
                } finally {
                    active--
                }
                if (!fetched) {
                    onResult(OpenResult.DownloadFailed)
                    return@launch
                }
            }
            DownloadHistory.record(app, request, file(app, request.fileId).length())
            onResult(surviving("open a download") { openStored(app, request.fileId, request.name) } ?: OpenResult.Failed)
        }
    }

    /**
     * The file's bytes, fetched first when it is not here (the bubble's ring follows it as for
     * any download); null when it cannot be had or is larger than [maxBytes]. Used for what the
     * app reads itself, such as a photo encrypted under a chat's key.
     */
    suspend fun bytes(context: Context, request: FileDownloadRequest, maxBytes: Long): ByteArray? {
        val app = context.applicationContext
        if (request.size > maxBytes) return null
        if (!isDownloaded(app, request.fileId) && !fetchOnce(app, request)) return null
        return withContext(Dispatchers.IO) {
            val stored = file(app, request.fileId)
            if (!stored.isFile || stored.length() > maxBytes) return@withContext null
            val data = stored.readBytes()
            cipher(app, request.fileId, Cipher.DECRYPT_MODE).updateInPlace(data, 0, data.size)
            data
        }
    }

    /**
     * One download per file, whoever asks: a tap on the bubble and the preview reading the same
     * file used to start two, both writing the one `.part` — the first to finish renamed it away
     * from under the other, or the two interleaved their bytes. Everyone after the first waits
     * for the download already running, which lives on the app scope and outlives its askers.
     */
    private suspend fun fetchOnce(context: Context, request: FileDownloadRequest): Boolean {
        val id = request.fileId
        val created = AppScope.async(Dispatchers.Main, start = CoroutineStart.LAZY) {
            progress[id] = 0f
            try {
                fetch(context, request).also { if (it) changed() }
            } finally {
                progress.remove(id)
                inFlight.remove(id)
            }
        }
        val running = inFlight.putIfAbsent(id, created)?.also { created.cancel() } ?: created
        running.start()
        return running.await()
    }

    /** Hands a file already here to the app that opens its type — or, for a package, only to share. */
    suspend fun openStored(context: Context, fileId: Long, name: String): OpenResult {
        val copy = plainCopy(context, fileId, name) ?: return OpenResult.Failed
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
        val type = mimeOf(name)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            if (installable(name)) throw ActivityNotFoundException()
            context.startActivity(view)
            OpenResult.Opened
        } catch (_: ActivityNotFoundException) {
            val send = Intent(Intent.ACTION_SEND)
                .setType(type)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching {
                context.startActivity(Intent.createChooser(send, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                OpenResult.Shared
            }.getOrDefault(OpenResult.Failed)
        }
    }

    /** The file decrypted under its own name in `<cache>/open/<fileId>/`, for another app or "Save as…". */
    suspend fun plainCopy(context: Context, fileId: Long, name: String): File? = withContext(Dispatchers.IO) {
        val stored = file(context, fileId)
        if (!stored.isFile) return@withContext null
        val directory = File(File(context.cacheDir, OPEN_DIRECTORY), fileId.toString())
        val copy = File(directory, safeName(name))
        if (copy.isFile && copy.length() == stored.length()) {
            copy.setLastModified(System.currentTimeMillis())
            return@withContext copy
        }
        directory.mkdirs()
        try {
            val cipher = cipher(context, fileId, Cipher.DECRYPT_MODE)
            stored.inputStream().use { input ->
                copy.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        cipher.updateInPlace(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            }
            copy
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            copy.delete()
            null
        }
    }

    /**
     * The decrypted copies last handed out before [before] are deleted: a copy is made for the app
     * that opens the file and used to stay in the clear, beside its encrypted original, until the
     * cache limit happened to take it. Opening the file again makes it anew.
     */
    fun sweepOpened(context: Context, before: Long) {
        File(context.cacheDir, OPEN_DIRECTORY).listFiles()?.forEach { directory ->
            val newest = directory.listFiles()?.maxOfOrNull { it.lastModified() } ?: 0L
            if (newest < before) directory.deleteRecursively()
        }
    }

    private suspend fun fetch(context: Context, request: FileDownloadRequest): Boolean {
        val url = request.resolveUrl() ?: return false
        return withContext(Dispatchers.IO) {
            val target = file(context, request.fileId)
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, "${request.fileId}.part")
            val connection = openHttp(url) ?: return@withContext false
            try {
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext false
                val total = connection.declaredLength.takeIf { it > 0 } ?: request.size
                val cipher = cipher(context, request.fileId, Cipher.ENCRYPT_MODE)
                var received = 0L
                var shown = -1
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
                            if (received > limitOf(request)) return@withContext false
                            if (total > 0) {
                                val percent = (received * 100 / total).toInt().coerceIn(0, 100)
                                if (percent != shown) {
                                    shown = percent
                                    withContext(Dispatchers.Main) { progress[request.fileId] = percent / 100f }
                                }
                            }
                        }
                    }
                }
                received > 0 && part.renameTo(target)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                false
            } finally {
                connection.disconnect()
                if (part.exists()) part.delete()
            }
        }
    }

    /**
     * As much as a download may bring: the size the message names, with a megabyte of slack, or
     * [MAX_UNSIZED_BYTES] when it names none — an address that streamed for ever filled the disk.
     */
    private fun limitOf(request: FileDownloadRequest): Long =
        if (request.size > 0) request.size + 1024L * 1024 else MAX_UNSIZED_BYTES

    private const val MAX_UNSIZED_BYTES = 4L * 1024 * 1024 * 1024

    /**
     * A package is never handed to the installer from a chat: one tap on a file somebody sent
     * would bring up "install this app?", under a permission the user may have given Komet for
     * its own updates. It is offered to share, like a file nothing opens.
     */
    internal fun installable(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in INSTALLABLE_EXTENSIONS

    private val INSTALLABLE_EXTENSIONS = setOf("apk", "apks", "apkm", "xapk")

    @OptIn(UnstableApi::class)
    private fun cipher(context: Context, fileId: Long, mode: Int): AesFlushingCipher =
        AesFlushingCipher(mode, MediaCipher.key(context), "$DIRECTORY:$fileId", 0L)

    private fun mimeOf(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
    }

    private fun safeName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().ifEmpty { "file" }.take(120)
}
