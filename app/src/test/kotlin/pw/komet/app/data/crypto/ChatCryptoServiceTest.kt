package pw.komet.app.data.crypto

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.kometcrypto.CryptoStatus
import pw.kometcrypto.KometCryptoException
import pw.komet.app.core.database.KometDatabase

private const val ACCOUNT = 42L
private const val CHAT = 7L
private const val OTHER_CHAT = 8L

/** Stands in for the native core: same failures, none of the cost. */
private class FakeCipher : MessageCipher {
    var derivations = 0
        private set

    override fun deriveKey(password: String): ByteArray {
        derivations++
        return password.toByteArray()
    }

    override fun encrypt(plaintext: String, key: ByteArray): String =
        "$PREFIX${String(key)}:$plaintext"

    override fun decrypt(text: String, key: ByteArray): String {
        if (!looksEncrypted(text)) throw KometCryptoException(CryptoStatus.NotEncrypted)
        val body = text.removePrefix(PREFIX)
        if (body.substringBefore(':') != String(key)) {
            throw KometCryptoException(CryptoStatus.WrongKey)
        }
        return body.substringAfter(':')
    }

    override fun looksEncrypted(text: String): Boolean = text.startsWith(PREFIX)

    private companion object {
        const val PREFIX = "enc|"
    }
}

private object PlainSecrets : SecretStorage {
    override fun wrap(secret: String): String = secret

    override fun unwrap(stored: String): String? = stored
}

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ChatCryptoServiceTest {
    private lateinit var database: KometDatabase
    private lateinit var cipher: FakeCipher
    private lateinit var crypto: ChatCryptoService

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KometDatabase::class.java,
        ).allowMainThreadQueries().build()
        cipher = FakeCipher()
        crypto = service()
    }

    @After
    fun tearDown() = runBlocking { database.close() }

    private fun service() = ChatCryptoService(ACCOUNT, database, cipher, PlainSecrets)

    private suspend fun enable(chatId: Long, password: String) {
        crypto.save(chatId, password, enabled = true)
    }

    @Test
    fun leavesAChatWithoutEncryptionAlone() = runTest {
        assertEquals(Encryption.NoKey, crypto.encrypt(CHAT, "hello"))
        assertEquals(Decryption.Plain, crypto.decrypt(CHAT, "enc|other:hello"))
    }

    @Test
    fun readsBackWhatItWrote() = runTest {
        enable(CHAT, "swordfish")

        val sealed = crypto.encrypt(CHAT, "встречаемся в семь")
        assertTrue(sealed is Encryption.Text)

        assertEquals(
            Decryption.Text("встречаемся в семь"),
            crypto.decrypt(CHAT, (sealed as Encryption.Text).value),
        )
    }

    @Test
    fun reportsAMessageSealedWithAnotherKey() = runTest {
        enable(CHAT, "mine")
        enable(OTHER_CHAT, "theirs")
        val theirs = (crypto.encrypt(OTHER_CHAT, "secret") as Encryption.Text).value

        assertEquals(Decryption.WrongKey, crypto.decrypt(CHAT, theirs))
    }

    @Test
    fun leavesPlainTextInAnEncryptedChatAsItIs() = runTest {
        enable(CHAT, "mine")

        assertEquals(Decryption.Plain, crypto.decrypt(CHAT, "написано до включения"))
    }

    @Test
    fun marksCipherTextAsUnreadableWhenNoKeyIsStored() = runTest {
        crypto.save(CHAT, "", enabled = true)

        assertEquals(Decryption.WrongKey, crypto.decrypt(CHAT, "enc|mine:secret"))
        assertEquals(Decryption.Plain, crypto.decrypt(CHAT, "обычный текст"))
        assertEquals(Encryption.NoKey, crypto.encrypt(CHAT, "hello"))
    }

    @Test
    fun derivesTheKeyOncePerChat() = runTest {
        enable(CHAT, "swordfish")

        repeat(5) { crypto.encrypt(CHAT, "message $it") }
        crypto.warmKey(CHAT)

        assertEquals(1, cipher.derivations)
    }

    @Test
    fun forgetsTheDerivedKeyWhenThePasswordChanges() = runTest {
        enable(CHAT, "old")
        val sealedWithOld = (crypto.encrypt(CHAT, "secret") as Encryption.Text).value

        enable(CHAT, "new")

        assertEquals(Decryption.WrongKey, crypto.decrypt(CHAT, sealedWithOld))
        assertEquals(2, cipher.derivations)
    }

    @Test
    fun anOutboxPreviewNeverShowsTheSealedTextEvenIfThePasswordWasDisabledAfterEnqueue() = runTest {
        enable(CHAT, "mine")
        val wire = requireNotNull(crypto.outgoing(CHAT, "mine to read"))
        assertEquals(Decryption.Text("mine to read"), crypto.outgoingPreview(CHAT, wire, null))
        crypto.save(CHAT, "", enabled = false)
        assertEquals(Decryption.WrongKey, crypto.outgoingPreview(CHAT, wire, null))
        assertEquals(Decryption.Plain, crypto.outgoingPreview(CHAT, "ordinary text", null))
    }

    @Test
    fun turningEncryptionOffStopsDecrypting() = runTest {
        enable(CHAT, "mine")
        val sealed = (crypto.encrypt(CHAT, "secret") as Encryption.Text).value

        crypto.save(CHAT, "mine", enabled = false)

        assertTrue(!crypto.isEnabled(CHAT))
        assertEquals(Decryption.Plain, crypto.decrypt(CHAT, sealed))
    }

    @Test
    fun survivesARestart() = runTest {
        enable(CHAT, "swordfish")
        val sealed = (crypto.encrypt(CHAT, "secret") as Encryption.Text).value

        val restarted = service()
        restarted.hydrate()

        assertTrue(restarted.isEnabled(CHAT))
        assertEquals(Decryption.Text("secret"), restarted.decrypt(CHAT, sealed))
    }

    @Test
    fun keepsAccountsApart() = runTest {
        enable(CHAT, "swordfish")

        val other = ChatCryptoService(ACCOUNT + 1, database, cipher, PlainSecrets)
        other.hydrate()

        assertTrue(!other.isEnabled(CHAT))
    }

    @Test
    fun aTextLeavesAnEncryptedChatSealedOrNotAtAll() = runTest {
        assertEquals("hello", crypto.outgoing(CHAT, "hello"))

        enable(CHAT, "swordfish")
        val sealed = crypto.outgoing(CHAT, "hello")
        assertEquals((crypto.encrypt(CHAT, "hello") as Encryption.Text).value, sealed)
        assertTrue(sealed != "hello")
        assertEquals("hello", crypto.outgoing(OTHER_CHAT, "hello"))

        assertNull(crypto.outgoing(CHAT, "x".repeat(MAX_ENCRYPTED_MESSAGE_LENGTH + 1)))
    }
}
