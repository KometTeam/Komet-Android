package pw.komet.app.backend.sdk

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kolibri.sdk.SessionStore
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import pw.komet.app.data.crypto.SecretStorage

/**
 * The SDK's session (token, device and instance ids, sync markers) kept in [file], wrapped by
 * [secrets] — the Keystore key the token has always been kept under. The file holds the
 * revision on its first line and the wrapped record on the second; it is replaced whole
 * through a sibling file, synced before the rename, so a crash leaves the old one or the new.
 *
 * One install signs in one account, so there is one slot, whichever account it holds.
 */
@OptIn(ExperimentalEncodingApi::class)
class SdkSessionStore(private val file: File, private val secrets: SecretStorage) : SessionStore() {
    override fun load(): ByteArray? = synchronized(lock) {
        val stored = read() ?: return null
        val record = secrets.unwrap(stored.wrapped) ?: throw IOException("session record cannot be unwrapped")
        Base64.decode(record)
    }

    override fun compareAndSave(expectedRevision: Long, record: ByteArray): Boolean = synchronized(lock) {
        if ((read()?.revision ?: 0L) != expectedRevision) return false
        write(expectedRevision + 1, secrets.wrap(Base64.encode(record)))
        true
    }

    override fun clear() {
        synchronized(lock) {
            if (file.exists() && !file.delete()) throw IOException("session record cannot be removed")
            sibling().delete()
        }
    }

    /** Whether a session is kept, without unwrapping it. */
    fun isPresent(): Boolean = synchronized(lock) { read() != null }

    private class Stored(val revision: Long, val wrapped: String)

    private fun read(): Stored? {
        if (!file.exists()) return null
        val lines = file.readText().split('\n')
        val revision = lines.getOrNull(0)?.toLongOrNull()?.takeIf { it > 0 }
        val wrapped = lines.getOrNull(1)?.takeIf { it.isNotEmpty() }
        if (revision == null || wrapped == null) throw IOException("session record is damaged")
        return Stored(revision, wrapped)
    }

    private fun write(revision: Long, wrapped: String) {
        file.parentFile?.mkdirs()
        val next = sibling()
        FileOutputStream(next).use { out ->
            out.write("$revision\n$wrapped".toByteArray())
            out.fd.sync()
        }
        if (!next.renameTo(file)) {
            next.delete()
            throw IOException("session record cannot be replaced")
        }
    }

    private fun sibling() = File(file.path + ".next")

    private val lock = Any()
}
