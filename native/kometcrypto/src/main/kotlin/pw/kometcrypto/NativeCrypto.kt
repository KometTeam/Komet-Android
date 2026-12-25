package pw.kometcrypto

internal object NativeCrypto {
    init {
        System.loadLibrary("komet_crypto_android")
    }

    external fun deriveKey(password: ByteArray): ByteArray

    external fun encryptMessage(plaintext: ByteArray, key: ByteArray, nonce: ByteArray): ByteArray

    external fun decryptMessage(text: ByteArray, key: ByteArray): ByteArray

    external fun looksEncryptedMessage(text: ByteArray): Boolean

    external fun encryptImageBlob(plaintext: ByteArray, key: ByteArray, nonce: ByteArray): ByteArray

    external fun decryptImageBlob(blob: ByteArray, key: ByteArray): ByteArray

    external fun looksEncryptedImageBlob(blob: ByteArray): Boolean
}
