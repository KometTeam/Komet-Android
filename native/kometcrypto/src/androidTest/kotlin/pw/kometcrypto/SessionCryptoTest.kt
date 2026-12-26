package pw.kometcrypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionCryptoTest {
    private val chatId = -7_000_000_003L
    private val aliceId = 5_000_000_001L
    private val bobId = 6_000_000_002L
    private val alice by lazy { KometCrypto.identityCreate() }
    private val bob by lazy { KometCrypto.identityCreate() }
    private val offer by lazy { KometCrypto.sessionOffer(alice, chatId, aliceId, bobId) }
    private val answer by lazy { KometCrypto.sessionAnswer(bob, chatId, bobId, aliceId, offer.text, null) }
    private val accepted by lazy { KometCrypto.sessionAccept(alice, offer.state, answer.text, null) }

    @Test
    fun identitiesHaveMatchingFingerprintsOnBothSides() {
        val mine = KometCrypto.identityPublicKey(alice)
        val peer = KometCrypto.identityPublicKey(bob)
        assertEquals(KometCrypto.IDENTITY_SIZE, alice.size)
        assertEquals(KometCrypto.PUBLIC_KEY_SIZE, mine.size)
        assertFalse(mine.contentEquals(peer))
        val digits = KometCrypto.fingerprint(aliceId, mine, bobId, peer)
        assertTrue(digits.matches(Regex("[0-9]{60}")))
        assertEquals(digits, KometCrypto.fingerprint(bobId, peer, aliceId, mine))
    }

    @Test
    fun handshakeCarriesTheOfferIdAndBothPublicKeys() {
        val prefixed = "🔐 Запрос\n${offer.text}"
        assertEquals(TextClass.Offer, KometCrypto.classifyText(prefixed))
        assertEquals(TextClass.Answer, KometCrypto.classifyText(answer.text))
        val request = KometCrypto.handshakePeek(prefixed)
        val response = KometCrypto.handshakePeek(answer.text)
        assertTrue(request.isOffer)
        assertFalse(response.isOffer)
        assertEquals(8, request.offerId.size)
        assertArrayEquals(request.offerId, response.offerId)
        assertArrayEquals(KometCrypto.identityPublicKey(alice), request.publicKey)
        assertArrayEquals(KometCrypto.identityPublicKey(bob), response.publicKey)
        val state = KometCrypto.sessionAccept(alice, offer.state, answer.text, response.publicKey)
        assertArrayEquals(response.publicKey, KometCrypto.sessionPeerPublicKey(state))
        assertArrayEquals(request.publicKey, KometCrypto.sessionPeerPublicKey(answer.state))
    }

    @Test
    fun rejectsADifferentPinnedPeerAndAnAlreadyAnsweredOffer() {
        val other = KometCrypto.identityPublicKey(KometCrypto.identityCreate())
        expectStatus(CryptoStatus.BadPeer) {
            KometCrypto.sessionAccept(alice, offer.state, answer.text, other)
        }
        expectStatus(CryptoStatus.Replay) {
            KometCrypto.sessionAnswer(bob, chatId, bobId, aliceId, offer.text, answer.state)
        }
    }

    @Test
    fun conversationAdvancesBothStatesAndPreservesContentTypes() {
        val greeting = "Привет! 🌎".encodeToByteArray()
        val sent = KometCrypto.sessionEncrypt(accepted, ContentType.Text, greeting)
        val received = KometCrypto.sessionDecrypt(answer.state, sent.text)
        assertEquals(ContentType.Text, received.contentType)
        assertArrayEquals(greeting, received.plaintext)

        val ticket = byteArrayOf(0, -1, 42, -128)
        val reply = KometCrypto.sessionEncrypt(received.state, ContentType.File, ticket)
        val opened = KometCrypto.sessionDecrypt(sent.state, reply.text)
        assertEquals(ContentType.File, opened.contentType)
        assertArrayEquals(ticket, opened.plaintext)
    }

    @Test
    fun outOfOrderMessagesOpenOnceEach() {
        val first = KometCrypto.sessionEncrypt(accepted, ContentType.Control, byteArrayOf(1))
        val second = KometCrypto.sessionEncrypt(first.state, ContentType.Control, byteArrayOf(2))
        val ahead = KometCrypto.sessionDecrypt(answer.state, second.text)
        assertArrayEquals(byteArrayOf(2), ahead.plaintext)
        val earlier = KometCrypto.sessionDecrypt(ahead.state, first.text)
        assertEquals(ContentType.Control, earlier.contentType)
        assertArrayEquals(byteArrayOf(1), earlier.plaintext)
        expectStatus(CryptoStatus.Replay) { KometCrypto.sessionDecrypt(earlier.state, first.text) }
        expectStatus(CryptoStatus.Replay) { KometCrypto.sessionDecrypt(earlier.state, second.text) }
    }

    @Test
    fun sessionLimitIsInBytes() {
        val full = KometCrypto.randomBytes(KometCrypto.SESSION_PLAINTEXT_MAX)
        expectStatus(CryptoStatus.TooLong) {
            KometCrypto.sessionEncrypt(accepted, ContentType.File, full + 1.toByte())
        }
        val sent = KometCrypto.sessionEncrypt(accepted, ContentType.File, full)
        assertArrayEquals(full, KometCrypto.sessionDecrypt(answer.state, sent.text).plaintext)
    }

    @Test
    fun distinguishesTheCoreSessionVectorFromLegacyAndOrdinaryText() {
        val session = "амщъ ыиьяци аълй рыавй кбпм оижрюасе кхдв ершг шылпэщдр илэяюрб хлэей гсыфщшй " +
            "эирдбзйу еъмк бгорт цпфзюь яогюь шамусфьх тлйтиым езкъ тцагпъы аъоь вщризт лзрнщ себээю"
        val legacy = KometCrypto.encryptMessage("old format", KometCrypto.randomBytes(32))
        assertEquals(TextClass.Session, KometCrypto.classifyText(session))
        assertEquals(TextClass.Legacy, KometCrypto.classifyText(legacy))
        assertEquals(TextClass.None, KometCrypto.classifyText("ordinary message"))
        assertEquals(TextClass.None, KometCrypto.classifyText(""))
    }

    @Test
    fun localSealBindsTheLabelAndGeneratesANewNonce() {
        val key = KometCrypto.randomBytes(KometCrypto.LOCAL_KEY_SIZE)
        val aad = "account:chat".encodeToByteArray()
        val blob = KometCrypto.localSeal(key, accepted, aad)
        assertEquals(accepted.size + 24 + KometCrypto.TAG_SIZE, blob.size)
        assertFalse(blob.contentEquals(KometCrypto.localSeal(key, accepted, aad)))
        assertArrayEquals(accepted, KometCrypto.localOpen(key, blob, aad))
        expectStatus(CryptoStatus.WrongKey) { KometCrypto.localOpen(key, blob, byteArrayOf(1)) }
        val empty = byteArrayOf()
        assertArrayEquals(empty, KometCrypto.localOpen(key, KometCrypto.localSeal(key, empty, empty), empty))
        KometCrypto.wipe(key)
        assertArrayEquals(ByteArray(KometCrypto.LOCAL_KEY_SIZE), key)
    }

    @Test
    fun exportNeedsThePasswordAndRestoresTheIdentity() {
        val password = "перенос".encodeToByteArray()
        val container = ByteBuffer.allocate(8 + alice.size).putInt(1).putInt(alice.size).put(alice).array()
        val blob = KometCrypto.exportSeal(password, memoryKib = 1024, passes = 1, container = container)
        expectStatus(CryptoStatus.WrongKey) { KometCrypto.exportOpen("other".encodeToByteArray(), blob) }
        assertArrayEquals(container, KometCrypto.exportOpen(password, blob))
    }

    @Test
    fun importedSessionMovesToAFreshChainThatThePeerCanRead() {
        val sent = KometCrypto.sessionEncrypt(accepted, ContentType.Text, "before".encodeToByteArray())
        val received = KometCrypto.sessionDecrypt(answer.state, sent.text)
        val password = "move".encodeToByteArray()
        val container = ByteBuffer.allocate(12 + alice.size + sent.state.size)
            .putInt(2).putInt(alice.size).put(alice).putInt(sent.state.size).put(sent.state).array()
        val blob = KometCrypto.exportSeal(password, 1024, 1, container)
        val imported = ByteBuffer.wrap(KometCrypto.exportOpen(password, blob))
        assertEquals(2, imported.int)
        assertArrayEquals(alice, ByteArray(imported.int).also { imported.get(it) })
        val session = ByteArray(imported.int).also { imported.get(it) }
        assertFalse(sent.state.contentEquals(session))
        val next = KometCrypto.sessionEncrypt(session, ContentType.Text, "after".encodeToByteArray())
        assertEquals("after", KometCrypto.sessionDecrypt(received.state, next.text).plaintext.decodeToString())
    }

    @Test
    fun fileChunksAdvanceOnlyOnSuccessAndFinishTogether() {
        val key = KometCrypto.randomBytes(KometCrypto.FILE_KEY_SIZE)
        val nonce = KometCrypto.randomBytes(KometCrypto.FILE_NONCE_SIZE)
        val sealer = KometCrypto.fileSealer(key, nonce)
        val opener = KometCrypto.fileOpener(key, nonce)
        try {
            val full = KometCrypto.randomBytes(KometCrypto.FILE_CHUNK_SIZE)
            val tail = KometCrypto.randomBytes(37)
            val first = sealer.chunk(full, last = false)
            val last = sealer.chunk(tail, last = true)
            assertEquals(full.size + KometCrypto.TAG_SIZE, first.size)
            assertEquals(tail.size + KometCrypto.TAG_SIZE, last.size)
            expectStatus(CryptoStatus.WrongKey) { opener.chunk(first, last = true) }
            assertArrayEquals(full, opener.chunk(first, last = false))
            assertArrayEquals(tail, opener.chunk(last, last = true))
            expectStatus(CryptoStatus.BadState) { opener.chunk(last, last = true) }
            expectStatus(CryptoStatus.BadState) { sealer.chunk(tail, last = true) }
        } finally {
            sealer.dispose()
            opener.dispose()
        }
    }

    @Test
    fun disposingAnUnfinishedFileInvalidatesItsContexts() {
        val key = KometCrypto.randomBytes(KometCrypto.FILE_KEY_SIZE)
        val nonce = KometCrypto.randomBytes(KometCrypto.FILE_NONCE_SIZE)
        val sealer = KometCrypto.fileSealer(key, nonce)
        val opener = KometCrypto.fileOpener(key, nonce)
        sealer.dispose()
        opener.dispose()
        expectStatus(CryptoStatus.BadState) { sealer.chunk(byteArrayOf(), last = true) }
        expectStatus(CryptoStatus.BadState) { opener.chunk(ByteArray(KometCrypto.TAG_SIZE), last = true) }
    }

    private fun expectStatus(expected: CryptoStatus, action: () -> Unit) {
        try {
            action()
            throw AssertionError("Expected $expected")
        } catch (failure: KometCryptoException) {
            assertEquals(expected, failure.status)
        }
    }
}
