package pw.komet.app.data.crypto

import pw.kometcrypto.FileOpener
import pw.kometcrypto.FileSealer
import pw.kometcrypto.KometCrypto
import java.io.ByteArrayOutputStream

/**
 * The original's end-to-end photo: the picture under a key of its own, sealed in chunks into a
 * `.kce` file, and a ticket — the key, the nonce, the size and a name — carried by the session
 * inside the message's text. The server sees ciphertext only, with no PNG around it.
 */
object E2eePhoto {
    const val EXTENSION = "kce"
    const val MAX_BYTES = 32L * 1024 * 1024
    private const val KEY = KometCrypto.FILE_KEY_SIZE
    private const val NONCE = KometCrypto.FILE_NONCE_SIZE
    private const val HEADER = KEY + NONCE + 8

    class Sealed(val file: ByteArray, val ticket: ByteArray)

    fun seal(png: ByteArray, name: String): Sealed {
        val key = KometCrypto.randomBytes(KEY)
        val nonce = KometCrypto.randomBytes(NONCE)
        var sealer: FileSealer? = null
        try {
            sealer = KometCrypto.fileSealer(key, nonce)
            val out = ByteArrayOutputStream(png.size + png.size / KometCrypto.FILE_CHUNK_SIZE * KometCrypto.TAG_SIZE + 64)
            var offset = 0
            while (true) {
                val last = png.size - offset <= KometCrypto.FILE_CHUNK_SIZE
                val end = if (last) png.size else offset + KometCrypto.FILE_CHUNK_SIZE
                out.write(sealer.chunk(png.copyOfRange(offset, end), last))
                offset = end
                if (last) break
            }
            return Sealed(out.toByteArray(), ticket(key, nonce, png.size.toLong(), name))
        } finally {
            sealer?.dispose()
            KometCrypto.wipe(key)
        }
    }

    /** Null for a ticket or a file that does not hold together: the far side cannot be trusted with sizes. */
    fun open(encrypted: ByteArray, ticket: ByteArray): ByteArray? {
        if (ticket.size < HEADER) return null
        val expected = (0 until 8).fold(0L) { value, index -> (value shl 8) or (ticket[KEY + NONCE + index].toLong() and 0xff) }
        if (expected <= 0 || expected > MAX_BYTES) return null
        val key = ticket.copyOfRange(0, KEY)
        var opener: FileOpener? = null
        return try {
            opener = KometCrypto.fileOpener(key, ticket.copyOfRange(KEY, KEY + NONCE))
            val step = KometCrypto.FILE_CHUNK_SIZE + KometCrypto.TAG_SIZE
            val out = ByteArrayOutputStream(expected.toInt())
            var offset = 0
            while (true) {
                val last = encrypted.size - offset <= step
                val end = if (last) encrypted.size else offset + step
                val plain = opener.chunk(encrypted.copyOfRange(offset, end), last)
                if (out.size() + plain.size > expected) return null
                out.write(plain)
                offset = end
                if (last) break
            }
            out.toByteArray().takeIf { it.size.toLong() == expected }
        } catch (_: Exception) {
            null
        } finally {
            opener?.dispose()
            KometCrypto.wipe(key)
        }
    }

    fun holds(name: String): Boolean = name.lowercase().endsWith(".$EXTENSION")

    private fun ticket(key: ByteArray, nonce: ByteArray, size: Long, name: String): ByteArray {
        val label = name.toByteArray()
        val ticket = ByteArray(HEADER + label.size)
        key.copyInto(ticket, 0)
        nonce.copyInto(ticket, KEY)
        for (index in 0 until 8) ticket[KEY + NONCE + index] = (size ushr (56 - 8 * index)).toByte()
        label.copyInto(ticket, HEADER)
        return ticket
    }
}
