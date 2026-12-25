package pw.komet.app.data.crypto

import pw.kometcrypto.KometCrypto

/** The native core behind a seam, so the service can be tested without loading the library. */
interface MessageCipher {
    fun deriveKey(password: String): ByteArray

    fun encrypt(plaintext: String, key: ByteArray): String

    fun decrypt(text: String, key: ByteArray): String

    fun looksEncrypted(text: String): Boolean

    fun encryptImage(image: ByteArray, key: ByteArray): ByteArray = throw UnsupportedOperationException()

    fun decryptImage(blob: ByteArray, key: ByteArray): ByteArray = throw UnsupportedOperationException()

    fun looksEncryptedImage(blob: ByteArray): Boolean = false
}

object NativeMessageCipher : MessageCipher {
    override fun deriveKey(password: String): ByteArray = KometCrypto.deriveKey(password)

    override fun encrypt(plaintext: String, key: ByteArray): String =
        KometCrypto.encryptMessage(plaintext, key)

    override fun decrypt(text: String, key: ByteArray): String =
        KometCrypto.decryptMessage(text, key)

    override fun looksEncrypted(text: String): Boolean = KometCrypto.looksEncrypted(text)

    override fun encryptImage(image: ByteArray, key: ByteArray): ByteArray = KometCrypto.encryptImageBlob(image, key)

    override fun decryptImage(blob: ByteArray, key: ByteArray): ByteArray = KometCrypto.decryptImageBlob(blob, key)

    override fun looksEncryptedImage(blob: ByteArray): Boolean = KometCrypto.looksEncryptedImageBlob(blob)
}
