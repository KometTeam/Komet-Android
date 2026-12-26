package pw.kometcrypto

enum class TextClass { None, Legacy, Offer, Answer, Session }

enum class ContentType(val code: Int) {
    Text(1),
    File(2),
    Control(3),
    ;

    companion object {
        fun of(code: Int): ContentType = entries.firstOrNull { it.code == code }
            ?: throw KometCryptoException(CryptoStatus.InvalidArgument)
    }
}

class HandshakePeek(val isOffer: Boolean, val offerId: ByteArray, val publicKey: ByteArray)

/** The next state to retain with the text, or the pending state for an offer. */
class SessionStep(val text: String, val state: ByteArray)

class SessionDecrypted(val contentType: ContentType, val plaintext: ByteArray, val state: ByteArray)

class FileSealer internal constructor(private val context: ByteArray) {
    @Synchronized
    fun chunk(plaintext: ByteArray, last: Boolean): ByteArray =
        NativeCrypto.fileChunk(context, plaintext, last, seal = true)

    @Synchronized
    fun dispose() = KometCrypto.wipe(context)
}

class FileOpener internal constructor(private val context: ByteArray) {
    @Synchronized
    fun chunk(ciphertext: ByteArray, last: Boolean): ByteArray =
        NativeCrypto.fileChunk(context, ciphertext, last, seal = false)

    @Synchronized
    fun dispose() = KometCrypto.wipe(context)
}
