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

    external fun identityCreate(seed: ByteArray): ByteArray

    external fun identityPublicKey(identity: ByteArray): ByteArray

    external fun fingerprint(myId: Long, myPublic: ByteArray, peerId: Long, peerPublic: ByteArray): ByteArray

    external fun classifyText(text: ByteArray): Int

    external fun handshakePeek(text: ByteArray): Array<ByteArray>

    external fun sessionOffer(
        identity: ByteArray,
        chatId: Long,
        myId: Long,
        peerId: Long,
        random: ByteArray,
    ): Array<ByteArray>

    external fun sessionAnswer(
        identity: ByteArray,
        chatId: Long,
        myId: Long,
        peerId: Long,
        offerText: ByteArray,
        oldState: ByteArray?,
        random: ByteArray,
    ): Array<ByteArray>

    external fun sessionAccept(
        identity: ByteArray,
        pending: ByteArray,
        answerText: ByteArray,
        expectedPeer: ByteArray?,
        random: ByteArray,
    ): ByteArray

    external fun sessionEncrypt(
        state: ByteArray,
        contentType: Int,
        plaintext: ByteArray,
        random: ByteArray,
    ): Array<ByteArray>

    external fun sessionDecrypt(state: ByteArray, text: ByteArray): Array<ByteArray>

    external fun sessionPeerPublicKey(state: ByteArray): ByteArray

    external fun localSeal(key: ByteArray, plaintext: ByteArray, aad: ByteArray, nonce: ByteArray): ByteArray

    external fun localOpen(key: ByteArray, blob: ByteArray, aad: ByteArray): ByteArray

    external fun exportSeal(
        password: ByteArray,
        memoryKib: Int,
        passes: Int,
        container: ByteArray,
        random: ByteArray,
    ): ByteArray

    external fun exportOpen(password: ByteArray, blob: ByteArray): ByteArray

    external fun fileInit(key: ByteArray, nonce: ByteArray, seal: Boolean): ByteArray

    external fun fileChunk(context: ByteArray, input: ByteArray, last: Boolean, seal: Boolean): ByteArray
}
