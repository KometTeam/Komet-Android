package pw.komet.app.data.media

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.AesFlushingCipher
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.Sink
import okio.Source
import okio.buffer
import okio.cipherSink
import okio.cipherSource
import pw.komet.app.data.crypto.KeystoreSecretStorage
import pw.komet.app.data.crypto.SecretStorage

/**
 * The key every media cache on disk is encrypted with — pictures, played videos, voices and
 * round notes — so a copy of the cache directory shows nothing without this device: 32 random
 * bytes kept only wrapped by the Keystore, as the database key is.
 *
 * Two forms, both AES-256 in counter mode. A file read whole (an image cache entry) starts with
 * its own random 16-byte IV ([EncryptedFileSystem]). A file played with seeking — a video cache
 * span, a voice, a note — is media3's `AesFlushingCipher` form: no header, the counter taken
 * from the hash of the item's cache key and the byte's place in the whole item, which is what
 * lets `AesCipherDataSource` start at any offset.
 *
 * When the key is created — on the first start of a build with encryption, or after the
 * Keystore lost the old one — whatever the caches held is deleted: it is either plaintext or
 * unreadable, and the server has it all.
 */
object MediaCipher {
    private const val PREFS = "media_cache"
    private const val KEY_WRAPPED = "key"
    private const val TAG = "MediaCipher"
    private val cacheDirectories = listOf("image_cache", "images", "voice", "notes")
    internal const val VIDEO_DIRECTORY = "video"
    private const val DOWNLOADS_DIRECTORY = "downloads"
    private const val OPEN_DIRECTORY = "open"

    @Volatile
    private var key: ByteArray? = null

    fun key(context: Context): ByteArray = key ?: synchronized(this) {
        key ?: load(context.applicationContext, KeystoreSecretStorage).also { key = it }
    }

    private fun load(context: Context, secrets: SecretStorage): ByteArray {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_WRAPPED, null)?.let { stored ->
            unwrapPatiently(secrets, stored)?.let { return hexBytes(it) }
            Log.w(TAG, "the media cache key no longer unwraps; dropping the caches")
        }
        dropCaches(context)
        val fresh = ByteArray(32).also(SecureRandom()::nextBytes)
        prefs.edit().putString(KEY_WRAPPED, secrets.wrap(fresh.joinToString("") { "%02x".format(it) })).commit()
        return fresh
    }

    /**
     * The Keystore fails now and then just after boot or an update; one failed unwrap used to
     * replace the key, and every downloaded file kept under the old one turned to noise.
     */
    private fun unwrapPatiently(secrets: SecretStorage, stored: String): String? {
        repeat(UNWRAP_ATTEMPTS) { attempt ->
            secrets.unwrap(stored)?.let { return it }
            if (attempt < UNWRAP_ATTEMPTS - 1) Thread.sleep(UNWRAP_PAUSE_MILLIS * (attempt + 1))
        }
        return null
    }

    private const val UNWRAP_ATTEMPTS = 3
    private const val UNWRAP_PAUSE_MILLIS = 150L

    @OptIn(UnstableApi::class)
    private fun dropCaches(context: Context) {
        cacheDirectories.forEach { File(context.cacheDir, it).deleteRecursively() }
        File(context.filesDir, DOWNLOADS_DIRECTORY).deleteRecursively()
        File(context.cacheDir, OPEN_DIRECTORY).deleteRecursively()
        val video = File(context.cacheDir, VIDEO_DIRECTORY)
        if (video.exists()) {
            runCatching { SimpleCache.delete(video, StandaloneDatabaseProvider(context)) }
            video.deleteRecursively()
        }
    }

    private fun hexBytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** Media3's counter-mode cipher for the item stored under [cacheKey], from its first byte. */
    @OptIn(UnstableApi::class)
    fun streamCipher(context: Context, cacheKey: String): AesFlushingCipher =
        AesFlushingCipher(Cipher.ENCRYPT_MODE, key(context), cacheKey, 0L)

    /** A file system for Coil's disk cache: entries are encrypted, its journal is not. */
    fun fileSystem(context: Context): FileSystem = EncryptedFileSystem(FileSystem.SYSTEM, key(context))
}

/**
 * Every file but the journal is written as a random IV followed by AES-CTR ciphertext and read
 * back through the same cipher. The journal holds only cache keys, which are ids, and is
 * appended to; an entry is always written whole, so appending to one is refused.
 */
internal class EncryptedFileSystem(delegate: FileSystem, private val key: ByteArray) : ForwardingFileSystem(delegate) {
    private val random = SecureRandom()

    override fun source(file: Path): Source {
        val source = super.source(file)
        if (plain(file)) return source
        val buffered = source.buffer()
        val iv = try {
            buffered.readByteArray(IV_SIZE.toLong())
        } catch (error: IOException) {
            buffered.close()
            throw error
        }
        return buffered.cipherSource(cipher(Cipher.DECRYPT_MODE, iv))
    }

    override fun sink(file: Path, mustCreate: Boolean): Sink {
        val sink = super.sink(file, mustCreate)
        if (plain(file)) return sink
        val iv = ByteArray(IV_SIZE).also(random::nextBytes)
        val buffered = sink.buffer()
        buffered.write(iv)
        return buffered.cipherSink(cipher(Cipher.ENCRYPT_MODE, iv))
    }

    override fun appendingSink(file: Path, mustExist: Boolean): Sink {
        if (!plain(file)) throw IOException("an encrypted cache entry cannot be appended to")
        return super.appendingSink(file, mustExist)
    }

    private fun cipher(mode: Int, iv: ByteArray): Cipher =
        Cipher.getInstance("AES/CTR/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv)) }

    private fun plain(file: Path) = file.name.startsWith("journal")

    private companion object {
        const val IV_SIZE = 16
    }
}
