package pw.komet.app.data.crypto

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pw.komet.app.core.database.E2eeSessionEntity
import pw.komet.app.core.database.E2eeTextEntity
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncStateEntity
import pw.kometcrypto.ContentType
import pw.kometcrypto.CryptoStatus
import pw.kometcrypto.KometCryptoException
import pw.kometcrypto.TextClass
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

enum class E2eePhase(val wire: String) {
    None("none"),
    Offered("offered"),
    PendingConsent("pendingConsent"),
    Established("established"),
    KeyChanged("keyChanged"),
    ;

    companion object {
        fun of(wire: String): E2eePhase = entries.firstOrNull { it.wire == wire } ?: None
    }
}

class E2eeSessionInfo(
    val phase: E2eePhase,
    val peerId: Long,
    val peerPublic: ByteArray? = null,
    val verified: Boolean = false,
    val offerText: String? = null,
    val offerMessageId: String? = null,
) {
    val needsAttention: Boolean get() = phase == E2eePhase.PendingConsent || phase == E2eePhase.KeyChanged

    /** A changed key is still a live session: turning it off would drop the chat into plaintext. */
    val hasSession: Boolean get() = phase == E2eePhase.Established || phase == E2eePhase.KeyChanged

    fun copy(
        phase: E2eePhase = this.phase,
        peerId: Long = this.peerId,
        peerPublic: ByteArray? = this.peerPublic,
        verified: Boolean = this.verified,
        offerText: String? = this.offerText,
        clearOffer: Boolean = false,
        offerMessageId: String? = this.offerMessageId,
    ) = E2eeSessionInfo(phase, peerId, peerPublic, verified, if (clearOffer) null else offerText, offerMessageId)
}

/** What one message of a dialog is to the end-to-end layer. */
sealed interface E2eeRead {
    /** Not an end-to-end text; the password mode or the plain text decides. */
    data object NotE2ee : E2eeRead

    data class Text(val value: String) : E2eeRead

    /** An offer or an answer: the line people read above the handshake. */
    data class Handshake(val label: String) : E2eeRead

    class File(val ticket: ByteArray) : E2eeRead

    data object Unreadable : E2eeRead
}

sealed interface E2eeEncryption {
    data class Text(val wire: String) : E2eeEncryption

    data object TooLong : E2eeEncryption

    /** A session moved from another device waits for one message of the peer's first. */
    data object AwaitingPeer : E2eeEncryption

    data object Failed : E2eeEncryption
}

/** How an offer and an answer leave the device: as ordinary messages of the dialog. */
interface E2eeTransport {
    suspend fun send(chatId: Long, text: String): String?

    suspend fun edit(chatId: Long, messageId: String, text: String)
}

/**
 * End-to-end encryption of dialogs, the original's `E2eeService`: an identity key per account, a
 * handshake carried by two messages, and a double ratchet in the C core. The ratchet state and the
 * plaintexts are kept sealed by a local key; the identity and that key are wrapped by the Keystore.
 *
 * Deviation: a message is decrypted when it is first read rather than when it is stored. Its
 * plaintext is kept under the ciphertext's hash ([E2eeTextEntity]), so every key is spent once,
 * whichever screen asks first. Operations on one chat run one at a time.
 */
@OptIn(ExperimentalEncodingApi::class)
class E2eeService(
    private val accountId: Long,
    database: KometDatabase,
    private val core: E2eeCore = NativeE2eeCore,
    private val secrets: SecretStorage = KeystoreSecretStorage,
    private val onChange: () -> Unit = {},
) {
    private val dao = database.e2ee()
    private val sync = database.syncState()
    private val sessions = MutableStateFlow<Map<Long, E2eeSessionInfo>>(emptyMap())
    private val states = ConcurrentHashMap<Long, ByteArray>()
    private val locks = ConcurrentHashMap<Long, Mutex>()
    private val secretLock = Mutex()

    @Volatile
    private var identityBytes: ByteArray? = null

    @Volatile
    private var localKeyBytes: ByteArray? = null

    @Volatile
    var transport: E2eeTransport? = null

    val all: StateFlow<Map<Long, E2eeSessionInfo>> = sessions.asStateFlow()

    suspend fun hydrate() {
        sessions.value = dao.sessions(accountId).associate { it.chatId to it.info() }
        onChange()
    }

    fun info(chatId: Long): E2eeSessionInfo? = sessions.value[chatId]

    internal fun isEncryptedText(text: String?): Boolean =
        !text.isNullOrEmpty() && runCatching { core.classify(text) != TextClass.None }.getOrDefault(true)

    fun phase(chatId: Long): E2eePhase = info(chatId)?.phase ?: E2eePhase.None

    fun isActive(chatId: Long): Boolean = info(chatId)?.hasSession == true

    fun isOn(chatId: Long): Boolean = phase(chatId) != E2eePhase.None

    fun activeChats(): Set<Long> = sessions.value.filterValues { it.hasSession }.keys

    fun fitsTransport(text: String): Boolean = text.toByteArray().size <= SESSION_PLAINTEXT_MAX

    suspend fun startOffer(chatId: Long, peerId: Long): Boolean = serial(chatId) {
        val transport = transport ?: return@serial false
        succeeds {
            val offer = core.offer(identity(), chatId, accountId, peerId)
            val messageId = transport.send(chatId, "$OFFER_PREFIX\n${offer.text}") ?: return@succeeds false
            val previous = info(chatId)
            persist(
                chatId,
                E2eeSessionInfo(
                    phase = E2eePhase.Offered,
                    peerId = peerId,
                    peerPublic = previous?.peerPublic,
                    verified = previous?.verified ?: false,
                    offerMessageId = messageId,
                ),
                offer.state,
            )
            true
        }
    }

    suspend fun acceptOffer(chatId: Long): Boolean = serial(chatId) { answer(chatId) }

    private suspend fun answer(chatId: Long): Boolean {
        val transport = transport ?: return false
        val current = info(chatId) ?: return false
        val offerText = current.offerText ?: return false
        return succeeds {
            val answer = core.answer(
                identity(),
                chatId,
                accountId,
                current.peerId,
                offerText,
                if (current.hasSession) state(chatId) else null,
            )
            transport.send(chatId, "$ANSWER_PREFIX\n${answer.text}") ?: return@succeeds false
            val peer = core.peek(offerText).publicKey
            persist(
                chatId,
                E2eeSessionInfo(
                    phase = E2eePhase.Established,
                    peerId = current.peerId,
                    peerPublic = peer,
                    verified = carryVerified(current, peer),
                ),
                answer.state,
            )
            true
        }
    }

    suspend fun declineOffer(chatId: Long) = serial(chatId) {
        val current = info(chatId) ?: return@serial
        if (current.phase == E2eePhase.KeyChanged) {
            persist(chatId, current.copy(phase = E2eePhase.Established, clearOffer = true), state(chatId))
        } else {
            forget(chatId)
        }
    }

    suspend fun resetSession(chatId: Long) = serial(chatId) { forget(chatId) }

    suspend fun setVerified(chatId: Long, verified: Boolean) = serial(chatId) {
        val current = info(chatId) ?: return@serial
        persist(chatId, current.copy(verified = verified), state(chatId))
    }

    /** In a changed key the key may be the same one; the banner says which. */
    fun offerChangesPeer(chatId: Long): Boolean {
        val current = info(chatId)
        val offer = current?.offerText ?: return true
        val known = current.peerPublic ?: return true
        return runCatching { !core.peek(offer).publicKey.contentEquals(known) }.getOrDefault(true)
    }

    suspend fun fingerprint(chatId: Long): String? {
        val current = info(chatId) ?: return null
        val peer = current.peerPublic ?: return null
        return runCatching { core.fingerprint(accountId, core.publicKey(identity()), current.peerId, peer) }.getOrNull()
    }

    suspend fun encryptText(chatId: Long, text: String): E2eeEncryption = encrypt(chatId, ContentType.Text, text.toByteArray())

    /** A photo's ticket ([E2eePhoto]) as the text of the message that carries its file. */
    suspend fun encryptTicket(chatId: Long, ticket: ByteArray): E2eeEncryption = encrypt(chatId, ContentType.File, ticket)

    private suspend fun encrypt(chatId: Long, contentType: ContentType, bytes: ByteArray): E2eeEncryption {
        if (bytes.size > SESSION_PLAINTEXT_MAX) return E2eeEncryption.TooLong
        return serial(chatId) {
            val current = info(chatId)?.takeIf { it.hasSession } ?: return@serial E2eeEncryption.Failed
            val state = state(chatId) ?: return@serial E2eeEncryption.Failed
            try {
                val step = core.encrypt(state, contentType, bytes)
                remember(chatId, step.text, if (contentType == ContentType.File) KIND_FILE else KIND_TEXT, bytes)
                persist(chatId, current, step.state)
                E2eeEncryption.Text(step.text)
            } catch (failure: KometCryptoException) {
                if (failure.status == CryptoStatus.AwaitingPeer) E2eeEncryption.AwaitingPeer else E2eeEncryption.Failed
            }
        }
    }

    /**
     * [peerId] is the dialog's other side, null outside a dialog or where the screen does not know it:
     * then only what is already known is answered, and nothing is spent.
     */
    suspend fun read(chatId: Long, senderId: Long?, peerId: Long?, text: String): E2eeRead {
        if (text.isEmpty() || (peerId == null && !isOn(chatId))) return E2eeRead.NotE2ee
        val kind = runCatching { core.classify(text) }.getOrDefault(TextClass.None)
        if (kind == TextClass.None) return E2eeRead.NotE2ee
        if (kind == TextClass.Legacy && !isActive(chatId)) return E2eeRead.NotE2ee
        known(chatId, text)?.let { return it }
        val peer = peerId?.takeIf { senderId == it && it != accountId } ?: return passive(kind, text)
        return serial(chatId) {
            known(chatId, text) ?: when (kind) {
                TextClass.Offer -> {
                    onOffer(chatId, peer, text)
                    remember(chatId, text, KIND_HANDSHAKE, null)
                    E2eeRead.Handshake(label(text))
                }
                TextClass.Answer -> {
                    onAnswer(chatId, peer, text)
                    remember(chatId, text, KIND_HANDSHAKE, null)
                    E2eeRead.Handshake(label(text))
                }
                TextClass.Session -> decryptIncoming(chatId, text, legacy = false)
                TextClass.Legacy -> decryptIncoming(chatId, text, legacy = true)
                TextClass.None -> E2eeRead.NotE2ee
            }
        }
    }

    private fun passive(kind: TextClass, text: String): E2eeRead = when (kind) {
        TextClass.Offer, TextClass.Answer -> E2eeRead.Handshake(label(text))
        TextClass.Session -> E2eeRead.Unreadable
        TextClass.Legacy, TextClass.None -> E2eeRead.NotE2ee
    }

    private suspend fun known(chatId: Long, text: String): E2eeRead? {
        val row = dao.text(accountId, chatId, wireKey(text)) ?: return null
        return when (row.kind) {
            KIND_TEXT -> row.sealed?.let { open(chatId, it) }?.let { E2eeRead.Text(it.decodeToString()) } ?: E2eeRead.Unreadable
            KIND_FILE -> row.sealed?.let { open(chatId, it) }?.let(E2eeRead::File) ?: E2eeRead.Unreadable
            KIND_HANDSHAKE -> E2eeRead.Handshake(label(text))
            else -> E2eeRead.Unreadable
        }
    }

    private suspend fun onOffer(chatId: Long, peerId: Long, text: String) {
        val peer = runCatching { core.peek(text).publicKey }.getOrNull() ?: return
        val current = info(chatId)
        when (current?.phase) {
            E2eePhase.Established -> persist(
                chatId,
                current.copy(
                    phase = E2eePhase.KeyChanged,
                    peerId = peerId,
                    offerText = text,
                    verified = samePeer(current, peer) && current.verified,
                ),
                state(chatId),
            )
            E2eePhase.Offered -> if (peerId < accountId) {
                persist(chatId, E2eeSessionInfo(E2eePhase.PendingConsent, peerId, offerText = text), null)
                answer(chatId)
            }
            else -> {
                val keyChanged = current?.phase == E2eePhase.KeyChanged
                persist(
                    chatId,
                    (current ?: E2eeSessionInfo(E2eePhase.None, peerId)).copy(
                        phase = if (keyChanged) E2eePhase.KeyChanged else E2eePhase.PendingConsent,
                        peerId = peerId,
                        offerText = text,
                        verified = carryVerified(current, peer),
                    ),
                    if (keyChanged) state(chatId) else null,
                )
            }
        }
    }

    private suspend fun onAnswer(chatId: Long, senderId: Long, text: String) {
        val current = info(chatId) ?: return
        if (current.phase != E2eePhase.Offered || current.peerId != senderId) return
        val pending = state(chatId) ?: return
        val peer = runCatching { core.peek(text).publicKey }.getOrNull() ?: return
        try {
            val state = core.accept(identity(), pending, text, current.peerPublic)
            persist(
                chatId,
                E2eeSessionInfo(
                    phase = E2eePhase.Established,
                    peerId = current.peerId,
                    peerPublic = peer,
                    verified = carryVerified(current, peer),
                    offerMessageId = current.offerMessageId,
                ),
                state,
            )
            val offerMessageId = current.offerMessageId
            val transport = transport
            if (offerMessageId != null && transport != null) {
                attempt { transport.edit(chatId, offerMessageId, OFFER_DONE_PREFIX) }
            }
        } catch (failure: KometCryptoException) {
            if (failure.status == CryptoStatus.BadPeer) {
                persist(chatId, current.copy(phase = E2eePhase.KeyChanged, verified = false, clearOffer = true), null)
            }
        }
    }

    /** The plaintext is stored before the ratchet moves on: its message key is already spent. */
    private suspend fun decryptIncoming(chatId: Long, text: String, legacy: Boolean): E2eeRead {
        val current = info(chatId)?.takeIf { it.hasSession }
            ?: return if (legacy) E2eeRead.NotE2ee else E2eeRead.Unreadable
        val state = state(chatId) ?: return if (legacy) E2eeRead.NotE2ee else E2eeRead.Unreadable
        return try {
            val opened = core.decrypt(state, text)
            val read = when (opened.contentType) {
                ContentType.Text -> {
                    remember(chatId, text, KIND_TEXT, opened.plaintext)
                    E2eeRead.Text(opened.plaintext.decodeToString())
                }
                ContentType.File -> {
                    remember(chatId, text, KIND_FILE, opened.plaintext)
                    E2eeRead.File(opened.plaintext)
                }
                ContentType.Control -> {
                    remember(chatId, text, KIND_FAILED, null)
                    E2eeRead.Unreadable
                }
            }
            persist(chatId, current, opened.state)
            read
        } catch (failure: KometCryptoException) {
            when {
                legacy -> E2eeRead.NotE2ee
                failure.status == CryptoStatus.NotEncrypted || failure.status == CryptoStatus.HandshakeMessage -> E2eeRead.NotE2ee
                else -> {
                    remember(chatId, text, KIND_FAILED, null)
                    E2eeRead.Unreadable
                }
            }
        }
    }

    /** A new identity drops every session; the peers will see the key change. */
    suspend fun rotateIdentity(): Boolean {
        for (chatId in sessions.value.keys.toList()) {
            serial(chatId) {
                states.remove(chatId)?.let(core::wipe)
                val current = info(chatId) ?: return@serial
                persist(chatId, E2eeSessionInfo(E2eePhase.None, current.peerId, current.peerPublic), null)
            }
        }
        return secretLock.withLock {
            succeeds {
                identityBytes?.let(core::wipe)
                val created = core.createIdentity()
                writeSecret(IDENTITY_KEY, created)
                identityBytes = created
                onChange()
                true
            }
        }
    }

    /**
     * The identity and every live session under one password. The sessions are dropped here at once:
     * two copies of a session would send under the same keys.
     */
    suspend fun exportTransfer(password: String): ByteArray? {
        val items = mutableListOf(identity())
        val exported = mutableListOf<Long>()
        for ((chatId, session) in sessions.value) {
            if (!session.hasSession) continue
            state(chatId)?.let {
                items.add(it)
                exported.add(chatId)
            }
        }
        val container = ByteArrayOutputStream().apply {
            write(be32(items.size))
            items.forEach {
                write(be32(it.size))
                write(it)
            }
        }.toByteArray()
        val blob = withContext(Dispatchers.Default) {
            runCatching { core.exportSeal(password.toByteArray(), EXPORT_MEMORY_KIB, EXPORT_PASSES, container) }.getOrNull()
        } ?: return null
        exported.forEach { chatId -> serial(chatId) { forget(chatId) } }
        return blob
    }

    /** How many sessions came over; null for a wrong password or a broken file. */
    suspend fun importTransfer(blob: ByteArray, password: String): Int? {
        val container = withContext(Dispatchers.Default) {
            runCatching { core.exportOpen(password.toByteArray(), blob) }.getOrNull()
        } ?: return null
        val items = TransferContainer.items(container) ?: return null
        if (items.isEmpty() || items.first().size != IDENTITY_SIZE) return null
        lock()
        secretLock.withLock { writeSecret(IDENTITY_KEY, items.first()) }
        var imported = 0
        for (state in items.drop(1)) {
            val header = TransferContainer.header(state) ?: continue
            if (header.myId != accountId) continue
            serial(header.chatId) {
                persist(
                    header.chatId,
                    E2eeSessionInfo(
                        phase = E2eePhase.Established,
                        peerId = header.peerId,
                        peerPublic = header.peerPublic,
                        verified = carryVerified(info(header.chatId), header.peerPublic),
                    ),
                    state,
                )
            }
            imported++
        }
        return imported
    }

    /** Secrets out of memory; they are read back from storage when needed. */
    fun lock() {
        states.values.forEach(core::wipe)
        states.clear()
        identityBytes?.let(core::wipe)
        identityBytes = null
        localKeyBytes?.let(core::wipe)
        localKeyBytes = null
    }

    private suspend fun forget(chatId: Long) {
        val current = info(chatId)
        states.remove(chatId)?.let(core::wipe)
        if (current?.peerPublic == null) {
            dao.deleteSession(accountId, chatId)
            sessions.update { it - chatId }
            onChange()
            return
        }
        persist(chatId, E2eeSessionInfo(E2eePhase.None, current.peerId, current.peerPublic, current.verified), null)
    }

    private suspend fun persist(chatId: Long, info: E2eeSessionInfo, state: ByteArray?) {
        val sealed = state?.let { core.localSeal(localKey(), it, aad("session", chatId)) }
        dao.putSession(
            E2eeSessionEntity(
                accountId = accountId,
                chatId = chatId,
                peerId = info.peerId,
                phase = info.phase.wire,
                state = sealed,
                peerPublic = info.peerPublic,
                verified = info.verified,
                offerText = info.offerText,
                offerMessageId = info.offerMessageId,
                updated = System.currentTimeMillis(),
            ),
        )
        if (state != null) states[chatId] = state.copyOf() else states.remove(chatId)
        val previous = sessions.value[chatId]
        sessions.update { it + (chatId to info) }
        if (previous?.phase != info.phase || previous.verified != info.verified || previous.offerText != info.offerText) onChange()
    }

    private suspend fun state(chatId: Long): ByteArray? {
        states[chatId]?.let { return it.copyOf() }
        val sealed = dao.session(accountId, chatId)?.state ?: return null
        return runCatching { core.localOpen(localKey(), sealed, aad("session", chatId)) }.getOrNull()
            ?.also { states[chatId] = it.copyOf() }
    }

    private suspend fun remember(chatId: Long, wire: String, kind: Int, plaintext: ByteArray?) {
        dao.putText(
            E2eeTextEntity(
                accountId = accountId,
                chatId = chatId,
                wire = wireKey(wire),
                kind = kind,
                sealed = plaintext?.let { core.localSeal(localKey(), it, aad("text", chatId)) },
            ),
        )
    }

    private suspend fun open(chatId: Long, sealed: ByteArray): ByteArray? =
        runCatching { core.localOpen(localKey(), sealed, aad("text", chatId)) }.getOrNull()

    private suspend fun identity(): ByteArray = secretLock.withLock {
        identityBytes?.copyOf() ?: (readSecret(IDENTITY_KEY) ?: core.createIdentity().also { writeSecret(IDENTITY_KEY, it) })
            .also { identityBytes = it.copyOf() }
    }

    private suspend fun localKey(): ByteArray = secretLock.withLock {
        localKeyBytes?.copyOf() ?: (readSecret(LOCAL_KEY) ?: core.random(LOCAL_KEY_SIZE).also { writeSecret(LOCAL_KEY, it) })
            .also { localKeyBytes = it.copyOf() }
    }

    private suspend fun readSecret(key: String): ByteArray? =
        sync.value(accountId, key)?.let(secrets::unwrap)?.let { runCatching { Base64.decode(it) }.getOrNull() }

    private suspend fun writeSecret(key: String, bytes: ByteArray) {
        sync.put(SyncStateEntity(accountId, key, secrets.wrap(Base64.encode(bytes))))
    }

    private fun aad(kind: String, chatId: Long) = "$kind/$accountId/$chatId".toByteArray()

    private fun samePeer(previous: E2eeSessionInfo?, peer: ByteArray) =
        previous?.peerPublic?.contentEquals(peer) == true

    private fun carryVerified(previous: E2eeSessionInfo?, peer: ByteArray) =
        samePeer(previous, peer) && previous?.verified == true

    private suspend fun <T> serial(chatId: Long, body: suspend () -> T): T =
        locks.getOrPut(chatId) { Mutex() }.withLock { body() }

    private suspend fun <T> attempt(body: suspend () -> T): T? = try {
        body()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun succeeds(body: suspend () -> Boolean): Boolean = attempt(body) ?: false

    private fun E2eeSessionEntity.info() = E2eeSessionInfo(
        phase = E2eePhase.of(phase),
        peerId = peerId,
        peerPublic = peerPublic,
        verified = verified,
        offerText = offerText,
        offerMessageId = offerMessageId,
    )

    companion object {
        const val OFFER_PREFIX = "🔐 Komet: запрос сквозного шифрования. Откройте этот чат в Komet, чтобы принять."
        const val ANSWER_PREFIX = "🔐 Komet: сквозное шифрование включено."
        const val OFFER_DONE_PREFIX = "🔐 Komet: запрос сквозного шифрования."

        const val SESSION_PLAINTEXT_MAX = 414
        private const val IDENTITY_SIZE = 64
        private const val LOCAL_KEY_SIZE = 32
        private const val EXPORT_MEMORY_KIB = 65536
        private const val EXPORT_PASSES = 3
        private const val IDENTITY_KEY = "e2ee_identity"
        private const val LOCAL_KEY = "e2ee_local"

        private const val KIND_TEXT = 1
        private const val KIND_FILE = 2
        private const val KIND_FAILED = 3
        private const val KIND_HANDSHAKE = 4

        fun label(text: String): String = text.substringBefore('\n')

        fun wireKey(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.trim().toByteArray())
                .joinToString("") { "%02x".format(it) }

        private fun be32(value: Int) = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())
    }
}

/** The transfer file's container: a count, then each item behind its length, all big-endian. */
object TransferContainer {
    class Header(val chatId: Long, val myId: Long, val peerId: Long, val peerPublic: ByteArray)

    fun items(container: ByteArray): List<ByteArray>? {
        if (container.size < 4) return null
        val count = be32(container, 0)
        var offset = 4
        val items = mutableListOf<ByteArray>()
        repeat(count) {
            if (offset + 4 > container.size) return items
            val length = be32(container, offset)
            offset += 4
            if (length < 0 || offset + length > container.size) return null
            items.add(container.copyOfRange(offset, offset + length))
            offset += length
        }
        return items
    }

    /** Where the C core's session state names its chat, both sides and the peer's key. */
    fun header(state: ByteArray): Header? {
        if (state.size < 66) return null
        return Header(be64(state, 2), be64(state, 10), be64(state, 18), state.copyOfRange(34, 66))
    }

    private fun be32(bytes: ByteArray, offset: Int): Int =
        (0 until 4).fold(0) { value, index -> (value shl 8) or (bytes[offset + index].toInt() and 0xff) }

    private fun be64(bytes: ByteArray, offset: Int): Long =
        (0 until 8).fold(0L) { value, index -> (value shl 8) or (bytes[offset + index].toLong() and 0xff) }
}
