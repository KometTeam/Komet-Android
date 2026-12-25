package pw.kometcrypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The vectors come from the C core's own suite, which pins them against the Rust build the Flutter client uses. */
@RunWith(AndroidJUnit4::class)
class KometCryptoTest {
    private val fixtureKey = ByteArray(32) { (it * 7 + 3).toByte() }

    @Test
    fun derivesTheDocumentedKey() {
        val key = KometCrypto.deriveKey("fixture-password-01")
        assertEquals(
            "2acd8a97ecc4690d5d90455991241200bb42e40b5c5efa334709a0eb17ad2e3d",
            key.joinToString("") { "%02x".format(it) },
        )
    }

    @Test
    fun readsWhatTheRustBuildWrote() {
        val encrypted = "ймау чзйыцяэ укяфмеои йцаныэшт жхсрж ярпцр щукз уугумчеб лвсхш " +
            "щрше ьдзфзчк хтхыс щпыи учфххфгх жшхон с"
        assertEquals("fixture-message-from-rust", KometCrypto.decryptMessage(encrypted, fixtureKey))
    }

    @Test
    fun roundTripsUnicode() {
        val plaintext = "Привет, мир! 🙂 encrypted"
        val encrypted = KometCrypto.encryptMessage(plaintext, fixtureKey)
        assertEquals(plaintext, KometCrypto.decryptMessage(encrypted, fixtureKey))
    }

    @Test
    fun everyMessageGetsItsOwnNonce() {
        val first = KometCrypto.encryptMessage("same text", fixtureKey)
        val second = KometCrypto.encryptMessage("same text", fixtureKey)
        assertTrue(first != second)
    }

    @Test
    fun refusesAnotherKey() {
        val encrypted = KometCrypto.encryptMessage("secret", fixtureKey)
        val other = ByteArray(32) { (fixtureKey[it].toInt() xor 0x5A).toByte() }
        val failure = runCatching { KometCrypto.decryptMessage(encrypted, other) }.exceptionOrNull()
        assertEquals(CryptoStatus.WrongKey, (failure as KometCryptoException).status)
    }

    @Test
    fun tellsCipherTextFromPlainText() {
        assertTrue(KometCrypto.looksEncrypted(KometCrypto.encryptMessage("secret", fixtureKey)))
        assertFalse(KometCrypto.looksEncrypted("обычное сообщение"))
        assertFalse(KometCrypto.looksEncrypted("plain message"))
    }

    /** A password typed on one device has to open messages sealed on another. */
    @Test
    fun aPasswordAloneIsEnoughToRead() {
        val here = KometCrypto.deriveKey("общий ключ")
        val there = KometCrypto.deriveKey("общий ключ")
        val sealed = KometCrypto.encryptMessage("встречаемся в семь", here)

        assertEquals("встречаемся в семь", KometCrypto.decryptMessage(sealed, there))
    }

    /** The last word ends where the bits do, so it may be shorter than four (the Rust vector ends in "с"). */
    @Test
    fun cipherTextIsCyrillicWordsTheServerAccepts() {
        val sealed = KometCrypto.encryptMessage("secret", KometCrypto.deriveKey("pass"))

        assertTrue(sealed.all { it == ' ' || it in 'а'..'я' })
        val words = sealed.split(' ')
        assertTrue(words.dropLast(1).all { it.length in 4..8 })
        assertTrue(words.last().length in 1..8)
    }

    @Test
    fun rejectsAnEmptyPassword() {
        val failure = runCatching { KometCrypto.deriveKey("") }.exceptionOrNull()
        assertEquals(CryptoStatus.EmptyPassword, (failure as KometCryptoException).status)
    }

    @Test
    fun anImageBlobComesBackThroughTrailingPadding() {
        val image = ByteArray(5000) { (it * 13).toByte() }
        val blob = KometCrypto.encryptImageBlob(image, fixtureKey)
        assertTrue(KometCrypto.looksEncryptedImageBlob(blob))
        val padded = blob + ByteArray(2) { 0x5A }
        assertTrue(image.contentEquals(KometCrypto.decryptImageBlob(padded, fixtureKey)))
    }

    @Test
    fun anImageBlobUnderAnotherKeyIsRefused() {
        val blob = KometCrypto.encryptImageBlob(ByteArray(64) { 1 }, fixtureKey)
        val failure = runCatching { KometCrypto.decryptImageBlob(blob, ByteArray(32)) }.exceptionOrNull()
        assertTrue(failure is KometCryptoException)
    }
}
