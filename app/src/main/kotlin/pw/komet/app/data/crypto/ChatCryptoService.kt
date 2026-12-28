package pw.komet.app.data.crypto

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pw.kometcrypto.CryptoStatus
import pw.kometcrypto.KometCryptoException
import pw.komet.app.core.database.KometDatabase
import java.util.concurrent.ConcurrentHashMap

/** What an encrypted chat shows for one message. */
sealed interface Decryption {
    data class Text(val value: String) : Decryption

    /** Ciphertext this device cannot read: another key, or none stored yet. */
    data object WrongKey : Decryption

    /** Never was encrypted — sent before the key was set, or by a client without one. */
    data object Plain : Decryption

    /** An end-to-end photo's ticket: the message's file opens with it ([E2eePhoto]). */
    class Ticket(val ticket: ByteArray) : Decryption
}

sealed interface Encryption {
    data class Text(val value: String) : Encryption

    data object NoKey : Encryption

    data object TooLong : Encryption

    /** An end-to-end session moved from another device: the peer has to write once first. */
    data object AwaitingPeer : Encryption

    data object Failed : Encryption
}

sealed interface ImageEncryption {
    class Sealed(val noisePng: ByteArray) : ImageEncryption

    data object NoKey : ImageEncryption

    data object Failed : ImageEncryption
}

/** What an encrypted chat shows for a photo sent as a noise PNG. */
sealed interface ImageDecryption {
    class Image(val bytes: ByteArray) : ImageDecryption

    data object WrongKey : ImageDecryption

    /** No key stored for the chat: nothing can be said about the picture yet. */
    data object NoKey : ImageDecryption

    /** An ordinary picture, not one of ours. */
    data object Plain : ImageDecryption
}

/**
 * Per-chat message encryption for one account.
 *
 * Deriving a key is Argon2id over 64 MB and takes about a second, so keys are derived
 * once per chat and kept in memory; one derivation runs at a time, otherwise a list of
 * encrypted chats would ask the allocator for 64 MB per chat at once.
 */
class ChatCryptoService(
    private val accountId: Long,
    database: KometDatabase,
    private val cipher: MessageCipher = NativeMessageCipher,
    secrets: SecretStorage = KeystoreSecretStorage,
    e2eeCore: E2eeCore = NativeE2eeCore,
) {
    private val store = ChatEncryptionStore(accountId, database, secrets)
    private val keys = ConcurrentHashMap<Long, ByteArray>()
    private val derivation = Mutex()
    private val changes = MutableStateFlow(0)
    private val encrypted = MutableStateFlow<Set<Long>>(emptySet())

    /** Dialogs' end-to-end sessions; the password mode below is what groups have. */
    val e2ee = E2eeService(accountId, database, e2eeCore, secrets, onChange = ::changed)

    /** Every chat that must not get plaintext: a password set, or a live end-to-end session. */
    val encryptedChats: StateFlow<Set<Long>> = encrypted.asStateFlow()

    /** Chats encrypted with a password only. */
    val passwordChats: StateFlow<Set<Long>> = store.encryptedChats

    /**
     * Bumped whenever a key or a switch changes, so what is already on screen is decrypted
     * again — a corrected password has to reach messages that read as unreadable.
     */
    val revision: StateFlow<Int> = changes.asStateFlow()

    suspend fun hydrate() {
        store.hydrate()
        e2ee.hydrate()
        changed()
    }

    private fun changed() {
        encrypted.value = store.encryptedChats.value + e2ee.activeChats()
        changes.value++
    }

    fun isEnabled(chatId: Long): Boolean = store.isEnabled(chatId) || e2ee.isActive(chatId)

    fun passwordEnabled(chatId: Long): Boolean = store.isEnabled(chatId)

    suspend fun password(chatId: Long): String? = store.password(chatId)

    /**
     * Under the derivation's lock: a key being derived from the old password (the chat just
     * opened) would otherwise land in [keys] after the removal and stay there until a restart.
     */
    suspend fun save(chatId: Long, password: String, enabled: Boolean) {
        derivation.withLock {
            store.save(chatId, password, enabled)
            keys.remove(chatId)
        }
        changed()
    }

    /** Called when a chat opens, so the first message is not typed into a second of waiting. */
    suspend fun warmKey(chatId: Long) {
        key(chatId)
    }

    /** An end-to-end session goes first; a password-only chat seals with its key. */
    suspend fun encrypt(chatId: Long, plaintext: String): Encryption {
        if (e2ee.isActive(chatId)) {
            return when (val sealed = e2ee.encryptText(chatId, plaintext)) {
                is E2eeEncryption.Text -> Encryption.Text(sealed.wire)
                E2eeEncryption.TooLong -> Encryption.TooLong
                E2eeEncryption.AwaitingPeer -> Encryption.AwaitingPeer
                E2eeEncryption.Failed -> Encryption.Failed
            }
        }
        val key = key(chatId) ?: return Encryption.NoKey
        return runCatching { Encryption.Text(cipher.encrypt(plaintext, key)) }
            .getOrElse { Encryption.Failed }
    }

    /**
     * A text as it may leave the device for [chatId]: itself where the chat is not encrypted, its
     * ciphertext where it is, and null when it cannot be sealed (no key, a failure, too long) —
     * never the plaintext then. Everything that sends a text without the chat's own composer goes
     * through this: a share from another app used to reach an encrypted chat in the clear.
     */
    suspend fun outgoing(chatId: Long, text: String): String? {
        if (!isEnabled(chatId)) return text
        val sealed = encrypt(chatId, text) as? Encryption.Text ?: return null
        return sealed.value.takeIf { it.length <= MAX_ENCRYPTED_MESSAGE_LENGTH }
    }

    internal suspend fun outgoingPreview(chatId: Long, text: String, peerId: Long?): Decryption {
        val result = decrypt(chatId, text, accountId, peerId)
        return if (result == Decryption.Plain) whenEncrypted(text) else result
    }

    /**
     * [senderId] and [peerId] (a dialog's other side) let an end-to-end text be read for the first time,
     * which spends its key; without them only what was read before is answered.
     */
    suspend fun decrypt(chatId: Long, text: String, senderId: Long? = null, peerId: Long? = null): Decryption {
        if (text.isEmpty()) return Decryption.Plain
        when (val read = e2ee.read(chatId, senderId, peerId, text)) {
            is E2eeRead.Text -> return Decryption.Text(read.value)
            is E2eeRead.Handshake -> return Decryption.Text(read.label)
            is E2eeRead.File -> return Decryption.Ticket(read.ticket)
            E2eeRead.Unreadable -> return Decryption.WrongKey
            E2eeRead.NotE2ee -> Unit
        }
        if (!store.isEnabled(chatId)) return Decryption.Plain
        val key = key(chatId) ?: return whenEncrypted(text)
        return try {
            Decryption.Text(cipher.decrypt(text, key))
        } catch (failure: KometCryptoException) {
            if (failure.status == CryptoStatus.WrongKey) Decryption.WrongKey else Decryption.Plain
        }
    }

    /**
     * The original's `encryptImageBytes`: the picture's bytes sealed under the chat's key and
     * dressed as a noise PNG ([NoisePng]), which the server takes for an ordinary file.
     */
    suspend fun encryptImage(chatId: Long, image: ByteArray): ImageEncryption {
        val key = key(chatId) ?: return ImageEncryption.NoKey
        return withContext(Dispatchers.Default) {
            runCatching { NoisePng.wrap(cipher.encryptImage(image, key)) }.getOrNull()
                ?.let(ImageEncryption::Sealed) ?: ImageEncryption.Failed
        }
    }

    suspend fun decryptImage(chatId: Long, noisePng: ByteArray): ImageDecryption {
        val blob = withContext(Dispatchers.Default) { NoisePng.unwrap(noisePng) } ?: return ImageDecryption.Plain
        val key = key(chatId) ?: return ImageDecryption.NoKey
        return withContext(Dispatchers.Default) {
            try {
                ImageDecryption.Image(cipher.decryptImage(blob, key))
            } catch (failure: KometCryptoException) {
                when {
                    failure.status == CryptoStatus.WrongKey -> ImageDecryption.WrongKey
                    runCatching { cipher.looksEncryptedImage(blob) }.getOrDefault(false) -> ImageDecryption.WrongKey
                    else -> ImageDecryption.Plain
                }
            }
        }
    }

    private fun whenEncrypted(text: String): Decryption =
        if (runCatching { cipher.looksEncrypted(text) }.getOrDefault(false)) {
            Decryption.WrongKey
        } else {
            Decryption.Plain
        }

    private suspend fun key(chatId: Long): ByteArray? {
        keys[chatId]?.let { return it }
        if (!store.isEnabled(chatId)) return null
        return derivation.withLock {
            keys[chatId] ?: withContext(Dispatchers.Default) {
                val password = store.password(chatId)?.takeIf { it.isNotEmpty() }
                password?.let { runCatching { cipher.deriveKey(it) }.getOrNull() }
            }?.also { keys[chatId] = it }
        }
    }
}

/** Ciphertext is several times longer than the text it carries; past this the server refuses it. */
const val MAX_ENCRYPTED_MESSAGE_LENGTH = 1000
