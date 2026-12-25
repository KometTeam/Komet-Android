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
}

sealed interface Encryption {
    data class Text(val value: String) : Encryption

    data object NoKey : Encryption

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
    accountId: Long,
    database: KometDatabase,
    private val cipher: MessageCipher = NativeMessageCipher,
    secrets: SecretStorage = KeystoreSecretStorage,
) {
    private val store = ChatEncryptionStore(accountId, database, secrets)
    private val keys = ConcurrentHashMap<Long, ByteArray>()
    private val derivation = Mutex()
    private val changes = MutableStateFlow(0)

    val encryptedChats: StateFlow<Set<Long>> = store.encryptedChats

    /**
     * Bumped whenever a key or a switch changes, so what is already on screen is decrypted
     * again — a corrected password has to reach messages that read as unreadable.
     */
    val revision: StateFlow<Int> = changes.asStateFlow()

    suspend fun hydrate() {
        store.hydrate()
        changes.value++
    }

    fun isEnabled(chatId: Long): Boolean = store.isEnabled(chatId)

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
        changes.value++
    }

    /** Called when a chat opens, so the first message is not typed into a second of waiting. */
    suspend fun warmKey(chatId: Long) {
        key(chatId)
    }

    suspend fun encrypt(chatId: Long, plaintext: String): Encryption {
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

    suspend fun decrypt(chatId: Long, text: String): Decryption {
        if (text.isEmpty() || !isEnabled(chatId)) return Decryption.Plain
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
        if (!isEnabled(chatId)) return null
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
