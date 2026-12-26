package pw.kometcrypto

import java.security.SecureRandom
import kotlin.text.Charsets.UTF_8

/**
 * Message and image encryption, as the C core defines it: an Argon2id key over the password,
 * ChaCha20-Poly1305 over the text, and a Cyrillic base32 alphabet that turns the sealed
 * bytes into something a chat server accepts as an ordinary message.
 */
object KometCrypto {
    const val IDENTITY_SIZE = 64
    const val PUBLIC_KEY_SIZE = 32
    const val SESSION_PLAINTEXT_MAX = 414
    const val LOCAL_KEY_SIZE = 32
    const val FILE_KEY_SIZE = 32
    const val FILE_NONCE_SIZE = 12
    const val FILE_CHUNK_SIZE = 65536
    const val TAG_SIZE = 16

    private const val NONCE_SIZE = 12
    private const val LOCAL_NONCE_SIZE = 24
    private const val SEED_SIZE = 32
    private const val OFFER_RANDOM_SIZE = 40
    private const val ANSWER_RANDOM_SIZE = 32
    private const val ACCEPT_RANDOM_SIZE = 32
    private const val ENCRYPT_RANDOM_SIZE = 32
    private const val EXPORT_RANDOM_SIZE = 40

    private val random = SecureRandom()

    fun randomBytes(size: Int): ByteArray {
        if (size < 0) throw KometCryptoException(CryptoStatus.InvalidArgument)
        return ByteArray(size).also(random::nextBytes)
    }

    fun wipe(bytes: ByteArray) = bytes.fill(0)

    private inline fun <T> withRandom(size: Int, block: (ByteArray) -> T): T {
        val bytes = randomBytes(size)
        return try {
            block(bytes)
        } finally {
            wipe(bytes)
        }
    }

    fun deriveKey(password: String): ByteArray = NativeCrypto.deriveKey(password.toByteArray(UTF_8))

    fun encryptMessage(plaintext: String, key: ByteArray): String {
        val nonce = randomBytes(NONCE_SIZE)
        return NativeCrypto.encryptMessage(plaintext.toByteArray(UTF_8), key, nonce).toString(UTF_8)
    }

    fun decryptMessage(text: String, key: ByteArray): String =
        NativeCrypto.decryptMessage(text.toByteArray(UTF_8), key).toString(UTF_8)

    fun looksEncrypted(text: String): Boolean =
        NativeCrypto.looksEncryptedMessage(text.toByteArray(UTF_8))

    /** An image's bytes sealed under the chat's key: a header naming the length, the nonce, the ciphertext. */
    fun encryptImageBlob(image: ByteArray, key: ByteArray): ByteArray {
        val nonce = randomBytes(NONCE_SIZE)
        return NativeCrypto.encryptImageBlob(image, key, nonce)
    }

    /** The blob may carry trailing noise (the PNG it travels in is padded); the header's length bounds it. */
    fun decryptImageBlob(blob: ByteArray, key: ByteArray): ByteArray = NativeCrypto.decryptImageBlob(blob, key)

    fun looksEncryptedImageBlob(blob: ByteArray): Boolean = NativeCrypto.looksEncryptedImageBlob(blob)

    fun identityCreate(): ByteArray = withRandom(SEED_SIZE) { NativeCrypto.identityCreate(it) }

    fun identityPublicKey(identity: ByteArray): ByteArray = NativeCrypto.identityPublicKey(identity)

    fun fingerprint(myId: Long, myPublic: ByteArray, peerId: Long, peerPublic: ByteArray): String =
        NativeCrypto.fingerprint(myId, myPublic, peerId, peerPublic).toString(UTF_8)

    fun classifyText(text: String): TextClass = TextClass.entries[NativeCrypto.classifyText(text.toByteArray(UTF_8))]

    fun handshakePeek(text: String): HandshakePeek {
        val (type, offerId, publicKey) = NativeCrypto.handshakePeek(text.toByteArray(UTF_8))
        return HandshakePeek(type[0].toInt() == 1, offerId, publicKey)
    }

    fun sessionOffer(identity: ByteArray, chatId: Long, myId: Long, peerId: Long): SessionStep =
        withRandom(OFFER_RANDOM_SIZE) {
            val (text, pending) = NativeCrypto.sessionOffer(identity, chatId, myId, peerId, it)
            SessionStep(text.toString(UTF_8), pending)
        }

    fun sessionAnswer(
        identity: ByteArray,
        chatId: Long,
        myId: Long,
        peerId: Long,
        offerText: String,
        oldState: ByteArray?,
    ): SessionStep = withRandom(ANSWER_RANDOM_SIZE) {
        val (text, state) = NativeCrypto.sessionAnswer(
            identity, chatId, myId, peerId, offerText.toByteArray(UTF_8), oldState, it,
        )
        SessionStep(text.toString(UTF_8), state)
    }

    fun sessionAccept(
        identity: ByteArray,
        pending: ByteArray,
        answerText: String,
        expectedPeer: ByteArray?,
    ): ByteArray = withRandom(ACCEPT_RANDOM_SIZE) {
        NativeCrypto.sessionAccept(identity, pending, answerText.toByteArray(UTF_8), expectedPeer, it)
    }

    fun sessionEncrypt(state: ByteArray, contentType: ContentType, plaintext: ByteArray): SessionStep =
        withRandom(ENCRYPT_RANDOM_SIZE) {
            val (text, next) = NativeCrypto.sessionEncrypt(state, contentType.code, plaintext, it)
            SessionStep(text.toString(UTF_8), next)
        }

    fun sessionDecrypt(state: ByteArray, text: String): SessionDecrypted {
        val (type, plaintext, next) = NativeCrypto.sessionDecrypt(state, text.toByteArray(UTF_8))
        return SessionDecrypted(ContentType.of(type[0].toInt()), plaintext, next)
    }

    fun sessionPeerPublicKey(state: ByteArray): ByteArray = NativeCrypto.sessionPeerPublicKey(state)

    fun localSeal(key: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray =
        withRandom(LOCAL_NONCE_SIZE) { NativeCrypto.localSeal(key, plaintext, aad, it) }

    fun localOpen(key: ByteArray, blob: ByteArray, aad: ByteArray): ByteArray =
        NativeCrypto.localOpen(key, blob, aad)

    fun exportSeal(password: ByteArray, memoryKib: Int, passes: Int, container: ByteArray): ByteArray =
        withRandom(EXPORT_RANDOM_SIZE) { NativeCrypto.exportSeal(password, memoryKib, passes, container, it) }

    /** Opening marks imported sessions to start a new sending chain. */
    fun exportOpen(password: ByteArray, blob: ByteArray): ByteArray = NativeCrypto.exportOpen(password, blob)

    fun fileSealer(key: ByteArray, nonce: ByteArray): FileSealer =
        FileSealer(NativeCrypto.fileInit(key, nonce, seal = true))

    fun fileOpener(key: ByteArray, nonce: ByteArray): FileOpener =
        FileOpener(NativeCrypto.fileInit(key, nonce, seal = false))
}
