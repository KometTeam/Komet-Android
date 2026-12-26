package pw.komet.app.data.crypto

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.core.database.KometDatabase
import pw.kometcrypto.ContentType
import pw.kometcrypto.CryptoStatus
import pw.kometcrypto.HandshakePeek
import pw.kometcrypto.KometCryptoException
import pw.kometcrypto.SessionDecrypted
import pw.kometcrypto.SessionStep
import pw.kometcrypto.TextClass

private const val ALICE = 1L
private const val BOB = 2L
private const val CHAT = ALICE xor BOB

/** The session's phases and the spent-once plaintexts, over a toy core that keeps the same contract. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class E2eeServiceTest {
    private lateinit var database: KometDatabase
    private val wire = Wire()
    private lateinit var alice: E2eeService
    private lateinit var bob: E2eeService

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KometDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        alice = E2eeService(ALICE, database, ToyCore(), OpenSecrets).also { it.transport = wire.from(ALICE) }
        bob = E2eeService(BOB, database, ToyCore(), OpenSecrets).also { it.transport = wire.from(BOB) }
    }

    @After
    fun tearDown() = database.close()

    private suspend fun E2eeService.receive(sender: Long, text: String) = read(CHAT, sender, sender, text)

    private suspend fun handshake() {
        assertTrue(alice.startOffer(CHAT, BOB))
        bob.receive(ALICE, wire.last(ALICE))
        assertTrue(bob.acceptOffer(CHAT))
        alice.receive(BOB, wire.last(BOB))
    }

    @Test
    fun anOfferWaitsForConsentAndTheAnswerEstablishesBothSides() = runTest {
        assertTrue(alice.startOffer(CHAT, BOB))
        assertEquals(E2eePhase.Offered, alice.phase(CHAT))

        val offer = wire.last(ALICE)
        assertTrue(bob.receive(ALICE, offer) is E2eeRead.Handshake)
        assertEquals(E2eePhase.PendingConsent, bob.phase(CHAT))
        assertTrue(bob.info(CHAT)!!.needsAttention)

        assertTrue(bob.acceptOffer(CHAT))
        assertEquals(E2eePhase.Established, bob.phase(CHAT))
        alice.receive(BOB, wire.last(BOB))
        assertEquals(E2eePhase.Established, alice.phase(CHAT))
        assertEquals(E2eeService.OFFER_DONE_PREFIX, wire.edits.single())
        assertEquals(alice.fingerprint(CHAT)?.length, 60)
        assertEquals(alice.fingerprint(CHAT), bob.fingerprint(CHAT))
    }

    @Test
    fun aMessageKeyIsSpentOnceAndTheSenderReadsItsOwnText() = runTest {
        handshake()
        val sent = alice.encryptText(CHAT, "привет") as E2eeEncryption.Text

        assertEquals(E2eeRead.Text("привет"), alice.read(CHAT, ALICE, BOB, sent.wire))
        assertEquals(E2eeRead.Text("привет"), bob.receive(ALICE, sent.wire))
        assertEquals(E2eeRead.Text("привет"), bob.receive(ALICE, sent.wire))
        assertEquals(E2eeRead.Text("привет"), bob.read(CHAT, null, null, sent.wire))
    }

    @Test
    fun anOfferSeenAgainDoesNotAskTwiceAndADeclinedNewOfferKeepsTheSession() = runTest {
        handshake()
        bob.receive(ALICE, wire.sent(ALICE).first())
        assertEquals(E2eePhase.Established, bob.phase(CHAT))

        assertTrue(alice.startOffer(CHAT, BOB))
        bob.receive(ALICE, wire.last(ALICE))
        assertEquals(E2eePhase.KeyChanged, bob.phase(CHAT))
        assertTrue(bob.isActive(CHAT))
        assertFalse(bob.offerChangesPeer(CHAT))

        bob.declineOffer(CHAT)
        assertEquals(E2eePhase.Established, bob.phase(CHAT))
    }

    @Test
    fun tooLongTextsAndTextsFromOutsideTheDialogAreNotSpent() = runTest {
        handshake()
        assertEquals(E2eeEncryption.TooLong, alice.encryptText(CHAT, "я".repeat(300)))
        val sent = alice.encryptText(CHAT, "раз") as E2eeEncryption.Text
        assertEquals(E2eeRead.Unreadable, bob.read(CHAT, 99L, ALICE, sent.wire))
        assertEquals(E2eeRead.Text("раз"), bob.receive(ALICE, sent.wire))
        assertEquals(E2eeRead.NotE2ee, bob.receive(ALICE, "обычный текст"))
    }

    @Test
    fun resetForgetsTheSessionButRemembersTheVerifiedPeer() = runTest {
        handshake()
        bob.setVerified(CHAT, true)
        bob.resetSession(CHAT)
        assertEquals(E2eePhase.None, bob.phase(CHAT))
        assertFalse(bob.isActive(CHAT))
        assertNotNull(bob.info(CHAT)?.peerPublic)
        assertTrue(bob.info(CHAT)!!.verified)
    }

    @Test
    fun theTransferMovesTheSessionsAndDropsThemHere() = runTest {
        handshake()
        val blob = alice.exportTransfer("пароль")!!
        assertFalse(alice.isActive(CHAT))
        val moved = E2eeService(ALICE, database, ToyCore(), OpenSecrets)
        assertEquals(null, moved.importTransfer(blob, "не тот"))
        assertEquals(1, moved.importTransfer(blob, "пароль"))
        assertTrue(moved.isActive(CHAT))
    }
}

private object OpenSecrets : SecretStorage {
    override fun wrap(secret: String) = secret

    override fun unwrap(stored: String) = stored
}

private class Wire {
    private val texts = mutableMapOf<Long, MutableList<String>>()
    val edits = mutableListOf<String>()

    fun sent(from: Long): List<String> = texts[from].orEmpty()

    fun last(from: Long): String = sent(from).last()

    fun from(account: Long) = object : E2eeTransport {
        override suspend fun send(chatId: Long, text: String): String {
            texts.getOrPut(account) { mutableListOf() }.add(text)
            return "${account}0${sent(account).size}"
        }

        override suspend fun edit(chatId: Long, messageId: String, text: String) {
            edits.add(text)
        }
    }
}

/**
 * A stand-in with the core's contract and none of its security: a handshake names both public
 * keys, a session text names its sender's key, a counter and the plaintext; a counter is accepted once.
 */
private class ToyCore : E2eeCore {
    private var seed = 0

    override fun random(size: Int) = ByteArray(size) { (seed++).toByte() }

    override fun wipe(bytes: ByteArray) = bytes.fill(0)

    override fun createIdentity() = ByteArray(64) { (it + 7 * ++seed).toByte() }

    override fun publicKey(identity: ByteArray) = identity.copyOf(32)

    override fun fingerprint(myId: Long, myPublic: ByteArray, peerId: Long, peerPublic: ByteArray): String {
        val keys = listOf(myId to myPublic, peerId to peerPublic).sortedBy { it.first }
        val digest = keys.joinToString("") { it.second.hex() }.hashCode().toLong().and(0xffffffffL)
        return digest.toString().padStart(60, '0')
    }

    override fun classify(text: String): TextClass = when {
        "OFR:" in text -> TextClass.Offer
        "ANS:" in text -> TextClass.Answer
        "SES:" in text -> TextClass.Session
        else -> TextClass.None
    }

    override fun peek(text: String): HandshakePeek {
        val body = text.substringAfter("OFR:", "").ifEmpty { text.substringAfter("ANS:") }
        return HandshakePeek(isOffer = "OFR:" in text, offerId = ByteArray(8), publicKey = body.substringBefore(':').unhex())
    }

    override fun offer(identity: ByteArray, chatId: Long, myId: Long, peerId: Long) =
        SessionStep("OFR:${publicKey(identity).hex()}:${seed++}", publicKey(identity))

    override fun answer(identity: ByteArray, chatId: Long, myId: Long, peerId: Long, offerText: String, oldState: ByteArray?): SessionStep {
        val peer = peek(offerText).publicKey
        return SessionStep("ANS:${publicKey(identity).hex()}", state(publicKey(identity), peer, emptySet(), 0))
    }

    override fun accept(identity: ByteArray, pending: ByteArray, answerText: String, expectedPeer: ByteArray?): ByteArray {
        val peer = peek(answerText).publicKey
        if (expectedPeer != null && !expectedPeer.contentEquals(peer)) throw KometCryptoException(CryptoStatus.BadPeer)
        return state(publicKey(identity), peer, emptySet(), 0)
    }

    override fun encrypt(state: ByteArray, contentType: ContentType, plaintext: ByteArray): SessionStep {
        val (mine, peer, seen, next) = read(state)
        return SessionStep("SES:${mine.hex()}:$next:${plaintext.hex()}", state(mine, peer, seen, next + 1))
    }

    override fun decrypt(state: ByteArray, text: String): SessionDecrypted {
        val (mine, peer, seen, next) = read(state)
        val parts = text.substringAfter("SES:").split(':')
        if (!parts[0].unhex().contentEquals(peer)) throw KometCryptoException(CryptoStatus.WrongKey)
        val counter = parts[1].toInt()
        if (counter in seen) throw KometCryptoException(CryptoStatus.Replay)
        return SessionDecrypted(ContentType.Text, parts[2].unhex(), state(mine, peer, seen + counter, next))
    }

    override fun localSeal(key: ByteArray, plaintext: ByteArray, aad: ByteArray) = byteArrayOf(aad.size.toByte()) + aad + plaintext

    override fun localOpen(key: ByteArray, blob: ByteArray, aad: ByteArray): ByteArray {
        val size = blob[0].toInt()
        if (!blob.copyOfRange(1, 1 + size).contentEquals(aad)) throw KometCryptoException(CryptoStatus.WrongKey)
        return blob.copyOfRange(1 + size, blob.size)
    }

    override fun exportSeal(password: ByteArray, memoryKib: Int, passes: Int, container: ByteArray) =
        byteArrayOf(password.size.toByte()) + password + container

    override fun exportOpen(password: ByteArray, blob: ByteArray): ByteArray {
        if (!blob.copyOfRange(1, 1 + blob[0]).contentEquals(password)) throw KometCryptoException(CryptoStatus.WrongKey)
        return blob.copyOfRange(1 + blob[0], blob.size)
    }

    /** Laid out where the transfer reads a real state: chat, me and the peer at 2, 10, 18, the peer's key at 34. */
    private fun state(mine: ByteArray, peer: ByteArray, seen: Set<Int>, next: Int): ByteArray {
        val header = ByteArray(66)
        be64(CHAT).copyInto(header, 2)
        be64(ALICE).copyInto(header, 10)
        be64(BOB).copyInto(header, 18)
        peer.copyInto(header, 34)
        return header + "${mine.hex()}|${seen.joinToString(",")}|$next".toByteArray()
    }

    private fun read(state: ByteArray): Quad {
        val peer = state.copyOfRange(34, 66)
        val (mine, seen, next) = state.copyOfRange(66, state.size).decodeToString().split('|')
        return Quad(mine.unhex(), peer, seen.split(',').filter { it.isNotEmpty() }.map { it.toInt() }.toSet(), next.toInt())
    }

    private data class Quad(val mine: ByteArray, val peer: ByteArray, val seen: Set<Int>, val next: Int)

    private fun be64(value: Long) = ByteArray(8) { (value ushr (56 - 8 * it)).toByte() }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private fun String.unhex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
