package pw.komet.app.data.crypto

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.CancellationException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import pw.komet.app.data.downloads.FileDownloadRequest
import pw.komet.app.data.downloads.FileDownloads

/** What a photo sent encrypted shows. */
sealed interface EncryptedPhotoView {
    class Decrypted(val bitmap: Bitmap) : EncryptedPhotoView

    data object WrongKey : EncryptedPhotoView

    /** Too large to fetch by itself, not to be had, or no key yet: a tap tries again. */
    data object Locked : EncryptedPhotoView

    /** An ordinary PNG someone sent in the chat. */
    data object Plain : EncryptedPhotoView
}

/**
 * The original's `EncryptedPhotoCache`: a `.png` file in an encrypted chat is fetched (up to
 * 32 MB by itself, three at a time), read back out of its noise PNG and decrypted under the
 * chat's key. Deviation: the decrypted picture is kept only in memory (the newest, up to
 * 48 MB of pixels) — the original writes it to disk in the clear — and the file stays stored
 * encrypted like every download, so a second look decrypts again without fetching.
 * A change of key or switch ([ChatCryptoService.revision]) forgets every result.
 */
class EncryptedPhotos(private val scope: CoroutineScope, private val crypto: ChatCryptoService) {
    private val views = mutableStateMapOf<String, EncryptedPhotoView>()
    private val running = HashSet<String>()
    private val permits = Semaphore(MAX_CONCURRENT)
    private val bitmaps = object : LruCache<String, Bitmap>(MAX_PIXEL_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private var revision = crypto.revision.value

    /**
     * Null while it is being fetched or decrypted, or once the key changed under it; read during
     * composition, so it writes nothing — the next [request] forgets what is stale.
     */
    fun view(chatId: Long, fileId: Long): EncryptedPhotoView? {
        if (crypto.revision.value != revision) return null
        val key = key(chatId, fileId)
        val view = views[key]
        return if (view is EncryptedPhotoView.Decrypted && bitmaps.get(key) == null) null else view
    }

    /** Starts fetching and decrypting unless it is already known or under way; [force] retries a locked one. */
    fun request(context: Context, chatId: Long, request: FileDownloadRequest, force: Boolean = false, ticket: ByteArray? = null) {
        val current = crypto.revision.value
        if (current != revision) {
            revision = current
            views.clear()
            bitmaps.evictAll()
        }
        val key = key(chatId, request.fileId)
        val known = view(chatId, request.fileId)
        if (known != null && !(force && known == EncryptedPhotoView.Locked)) return
        if (!running.add(key)) return
        views.remove(key)
        val generation = revision
        scope.launch {
            val view = try {
                permits.withPermit { resolve(context, chatId, request, force, ticket) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                EncryptedPhotoView.Locked
            } finally {
                withContext(Dispatchers.Main) { running.remove(key) }
            }
            withContext(Dispatchers.Main) {
                if (generation != revision) return@withContext
                if (view is EncryptedPhotoView.Decrypted) bitmaps.put(key, view.bitmap)
                views[key] = view
            }
        }
    }

    private suspend fun resolve(
        context: Context,
        chatId: Long,
        request: FileDownloadRequest,
        force: Boolean,
        ticket: ByteArray?,
    ): EncryptedPhotoView {
        val limit = when {
            ticket != null -> E2eePhoto.MAX_BYTES + 1024L * 1024
            force -> NoisePng.MAX_DECODED_BYTES + 1024L * 1024
            else -> MAX_AUTO_BYTES
        }
        val bytes = FileDownloads.bytes(context, request, limit) ?: return EncryptedPhotoView.Locked
        if (ticket != null) {
            return unwrapping.withLock {
                withContext(Dispatchers.Default) {
                    E2eePhoto.open(bytes, ticket)?.let(::decode)?.let(EncryptedPhotoView::Decrypted) ?: EncryptedPhotoView.WrongKey
                }
            }
        }
        return unwrapping.withLock {
            when (val result = crypto.decryptImage(chatId, bytes)) {
                is ImageDecryption.Image -> withContext(Dispatchers.Default) {
                    decode(result.bytes)?.let(EncryptedPhotoView::Decrypted) ?: EncryptedPhotoView.WrongKey
                }
                ImageDecryption.WrongKey -> EncryptedPhotoView.WrongKey
                ImageDecryption.NoKey -> EncryptedPhotoView.Locked
                ImageDecryption.Plain -> EncryptedPhotoView.Plain
            }
        }
    }

    /**
     * One picture is unwrapped at a time: a `.png` of the full 32 MB holds several times that in
     * memory while it is read, three at once ran the process out of it — and any member of the
     * chat can post such a file, which is fetched by itself. Running out is caught in [request]
     * and leaves the picture locked.
     */
    private val unwrapping = Mutex()

    private fun decode(png: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(png, 0, png.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_DIMENSION) sample *= 2
        return BitmapFactory.decodeByteArray(png, 0, png.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun key(chatId: Long, fileId: Long) = "$chatId:$fileId"

    companion object {
        const val MAX_AUTO_BYTES = 32L * 1024 * 1024
        private const val MAX_CONCURRENT = 3
        private const val MAX_PIXEL_BYTES = 48 * 1024 * 1024
        private const val MAX_DIMENSION = 2560

        /** The original's `isViewableImage`: an encrypted photo always travels as a `.png`. */
        fun holdsImage(name: String): Boolean = name.lowercase().endsWith(".png")
    }
}
