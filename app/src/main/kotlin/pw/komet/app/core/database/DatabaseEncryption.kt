package pw.komet.app.core.database

import android.content.Context
import android.util.Log
import java.io.File
import java.security.SecureRandom
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import pw.komet.app.data.crypto.KeystoreSecretStorage
import pw.komet.app.data.crypto.SecretStorage

/**
 * The database is SQLCipher, keyed by 32 random bytes that are stored only wrapped by the
 * Keystore (the auth token's key): a copy of the files — a backup, a forensic image — is
 * unreadable without this device. The key is handed over raw (`x'…'`), so opening skips
 * SQLCipher's own key derivation, which would only stretch a key that is already random.
 *
 * A database written before encryption is converted once, in place, by `sqlcipher_export`. A
 * key that cannot be unwrapped any more (the Keystore was wiped) leaves the files unreadable;
 * they are dropped and the cache starts over, since the server holds the history.
 */
object DatabaseEncryption {
    private const val PREFS = "database"
    private const val KEY_WRAPPED = "key"
    private const val TAG = "DatabaseEncryption"
    private val plaintextHeader = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    fun factory(context: Context, name: String, secrets: SecretStorage = KeystoreSecretStorage): SupportOpenHelperFactory {
        System.loadLibrary("sqlcipher")
        val file = context.getDatabasePath(name)
        val key = key(context, file, secrets)
        if (isPlaintext(file)) encryptInPlace(file, key)
        return SupportOpenHelperFactory(key)
    }

    private fun key(context: Context, file: File, secrets: SecretStorage): ByteArray {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_WRAPPED, null)?.let { stored ->
            unwrapPatiently(secrets, stored)?.let { return rawKey(it) }
            Log.w(TAG, "the database key no longer unwraps; starting the cache over")
            if (!isPlaintext(file)) delete(file)
        }
        if (file.exists() && !isPlaintext(file)) delete(file)
        val hex = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_WRAPPED, secrets.wrap(hex)).commit()
        return rawKey(hex)
    }

    /**
     * The Keystore fails now and then on some builds just after boot or an update; one failed
     * unwrap used to drop the database — the outbox, drafts and every chat's wrapped password with
     * it, none of which the server can give back. It is asked again a few times first.
     */
    private fun unwrapPatiently(secrets: SecretStorage, stored: String): String? {
        repeat(UNWRAP_ATTEMPTS) { attempt ->
            secrets.unwrap(stored)?.let { return it }
            if (attempt < UNWRAP_ATTEMPTS - 1) Thread.sleep(UNWRAP_PAUSE_MILLIS * (attempt + 1))
        }
        return null
    }

    private const val UNWRAP_ATTEMPTS = 4
    private const val UNWRAP_PAUSE_MILLIS = 150L

    private fun rawKey(hex: String) = "x'$hex'".toByteArray(Charsets.US_ASCII)

    internal fun isPlaintext(file: File): Boolean {
        if (!file.isFile || file.length() < plaintextHeader.size) return false
        val head = ByteArray(plaintextHeader.size)
        file.inputStream().use { if (it.read(head) != head.size) return false }
        return head.contentEquals(plaintextHeader)
    }

    /** `sqlcipher_export` into a sibling file, which then takes the original's place. */
    internal fun encryptInPlace(file: File, key: ByteArray) {
        val target = File(file.parentFile, file.name + ".encrypting")
        delete(target)
        runCatching {
            val plain = SQLiteDatabase.openDatabase(file.path, "", null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY, null)
            try {
                plain.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
                val version = plain.rawQuery("PRAGMA user_version", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
                plain.execSQL("ATTACH DATABASE ? AS encrypted KEY ?", arrayOf<Any>(target.path, String(key, Charsets.US_ASCII)))
                plain.rawQuery("SELECT sqlcipher_export('encrypted')", null).use { it.moveToFirst() }
                plain.execSQL("PRAGMA encrypted.user_version = $version")
                plain.execSQL("DETACH DATABASE encrypted")
            } finally {
                plain.close()
            }
            delete(file)
            check(target.renameTo(file)) { "could not move the encrypted database into place" }
        }.onFailure { error ->
            Log.e(TAG, "encrypting the existing database failed; starting the cache over", error)
            delete(target)
            delete(file)
        }
    }

    private fun delete(file: File) {
        listOf("", "-wal", "-shm", "-journal").forEach { File(file.path + it).delete() }
    }
}
