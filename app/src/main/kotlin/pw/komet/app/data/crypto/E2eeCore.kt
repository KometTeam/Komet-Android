package pw.komet.app.data.crypto

import pw.kometcrypto.ContentType
import pw.kometcrypto.HandshakePeek
import pw.kometcrypto.KometCrypto
import pw.kometcrypto.SessionDecrypted
import pw.kometcrypto.SessionStep
import pw.kometcrypto.TextClass

/** The session half of the native core behind a seam, so [E2eeService] is tested without the library. */
interface E2eeCore {
    fun random(size: Int): ByteArray

    fun wipe(bytes: ByteArray)

    fun createIdentity(): ByteArray

    fun publicKey(identity: ByteArray): ByteArray

    fun fingerprint(myId: Long, myPublic: ByteArray, peerId: Long, peerPublic: ByteArray): String

    fun classify(text: String): TextClass

    fun peek(text: String): HandshakePeek

    fun offer(identity: ByteArray, chatId: Long, myId: Long, peerId: Long): SessionStep

    fun answer(identity: ByteArray, chatId: Long, myId: Long, peerId: Long, offerText: String, oldState: ByteArray?): SessionStep

    fun accept(identity: ByteArray, pending: ByteArray, answerText: String, expectedPeer: ByteArray?): ByteArray

    fun encrypt(state: ByteArray, contentType: ContentType, plaintext: ByteArray): SessionStep

    fun decrypt(state: ByteArray, text: String): SessionDecrypted

    fun localSeal(key: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray

    fun localOpen(key: ByteArray, blob: ByteArray, aad: ByteArray): ByteArray

    fun exportSeal(password: ByteArray, memoryKib: Int, passes: Int, container: ByteArray): ByteArray

    fun exportOpen(password: ByteArray, blob: ByteArray): ByteArray
}

object NativeE2eeCore : E2eeCore {
    override fun random(size: Int) = KometCrypto.randomBytes(size)

    override fun wipe(bytes: ByteArray) = KometCrypto.wipe(bytes)

    override fun createIdentity() = KometCrypto.identityCreate()

    override fun publicKey(identity: ByteArray) = KometCrypto.identityPublicKey(identity)

    override fun fingerprint(myId: Long, myPublic: ByteArray, peerId: Long, peerPublic: ByteArray) =
        KometCrypto.fingerprint(myId, myPublic, peerId, peerPublic)

    override fun classify(text: String) = KometCrypto.classifyText(text)

    override fun peek(text: String) = KometCrypto.handshakePeek(text)

    override fun offer(identity: ByteArray, chatId: Long, myId: Long, peerId: Long) =
        KometCrypto.sessionOffer(identity, chatId, myId, peerId)

    override fun answer(identity: ByteArray, chatId: Long, myId: Long, peerId: Long, offerText: String, oldState: ByteArray?) =
        KometCrypto.sessionAnswer(identity, chatId, myId, peerId, offerText, oldState)

    override fun accept(identity: ByteArray, pending: ByteArray, answerText: String, expectedPeer: ByteArray?) =
        KometCrypto.sessionAccept(identity, pending, answerText, expectedPeer)

    override fun encrypt(state: ByteArray, contentType: ContentType, plaintext: ByteArray) =
        KometCrypto.sessionEncrypt(state, contentType, plaintext)

    override fun decrypt(state: ByteArray, text: String) = KometCrypto.sessionDecrypt(state, text)

    override fun localSeal(key: ByteArray, plaintext: ByteArray, aad: ByteArray) = KometCrypto.localSeal(key, plaintext, aad)

    override fun localOpen(key: ByteArray, blob: ByteArray, aad: ByteArray) = KometCrypto.localOpen(key, blob, aad)

    override fun exportSeal(password: ByteArray, memoryKib: Int, passes: Int, container: ByteArray) =
        KometCrypto.exportSeal(password, memoryKib, passes, container)

    override fun exportOpen(password: ByteArray, blob: ByteArray) = KometCrypto.exportOpen(password, blob)
}
