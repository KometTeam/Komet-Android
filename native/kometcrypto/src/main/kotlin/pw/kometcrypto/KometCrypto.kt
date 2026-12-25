package pw.kometcrypto

import java.security.SecureRandom
import kotlin.text.Charsets.UTF_8

/**
 * Message and image encryption, as the C core defines it: an Argon2id key over the password,
 * ChaCha20-Poly1305 over the text, and a Cyrillic base32 alphabet that turns the sealed
 * bytes into something a chat server accepts as an ordinary message.
 */
object KometCrypto {
    private const val NONCE_SIZE = 12

    private val random = SecureRandom()

    fun deriveKey(password: String): ByteArray = NativeCrypto.deriveKey(password.toByteArray(UTF_8))

    fun encryptMessage(plaintext: String, key: ByteArray): String {
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        return NativeCrypto.encryptMessage(plaintext.toByteArray(UTF_8), key, nonce).toString(UTF_8)
    }

    fun decryptMessage(text: String, key: ByteArray): String =
        NativeCrypto.decryptMessage(text.toByteArray(UTF_8), key).toString(UTF_8)

    fun looksEncrypted(text: String): Boolean =
        NativeCrypto.looksEncryptedMessage(text.toByteArray(UTF_8))

    /** An image's bytes sealed under the chat's key: a header naming the length, the nonce, the ciphertext. */
    fun encryptImageBlob(image: ByteArray, key: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        return NativeCrypto.encryptImageBlob(image, key, nonce)
    }

    /** The blob may carry trailing noise (the PNG it travels in is padded); the header's length bounds it. */
    fun decryptImageBlob(blob: ByteArray, key: ByteArray): ByteArray = NativeCrypto.decryptImageBlob(blob, key)

    fun looksEncryptedImageBlob(blob: ByteArray): Boolean = NativeCrypto.looksEncryptedImageBlob(blob)
}
