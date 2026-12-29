package pw.komet.app.data.chats

import pw.komet.app.core.coroutines.surviving
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pw.komet.app.backend.Api
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.OutboxEntity
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.UploadProgressStore
import pw.komet.app.data.media.decodeAttachments
import pw.komet.app.data.media.encodeAttachments
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** What the queue holds of one message, as a [OutboxDelivery] sends it. */
data class OutboxMessage(
    val chatId: Long,
    val cid: Long,
    val text: String,
    val replyToId: Long?,
    val elements: List<MessageElementPayload>,
)

/**
 * Where a cancel meets a running delivery. A delivery that can stop its send exactly hands the
 * stop over with [stopWith] — true when the message will surely not go out — and a cancel then
 * asks it alone. One that cannot calls [proceed] once nothing but the send is left: false means
 * the message was cancelled.
 */
class SendGate {
    private var stopped = false
    private var stopper: (() -> Boolean)? = null

    @Synchronized
    fun <T> stopWith(create: () -> T, stop: (T) -> Boolean): T {
        if (stopped) throw CancellationException()
        check(stopper == null)
        val operation = create()
        stopper = { stop(operation) }
        return operation
    }

    @Synchronized
    fun proceed(): Boolean {
        if (stopped || stopper != null) return false
        stopper = { false }
        return true
    }

    @Synchronized
    internal fun cancel(): Boolean {
        if (stopped) return true
        if (stopper?.invoke() == false) return false
        stopped = true
        return true
    }
}

/**
 * Puts the files up and sends the message in one go, as the SDK does. A stopped send throws `CancellationException`; a
 * failure that may have reached the server carries `ApiException.unknownDelivery`.
 */
fun interface OutboxDelivery {
    suspend fun deliver(
        message: OutboxMessage,
        attachments: List<PendingAttachment>,
        onProgress: (List<Float>) -> Unit,
        gate: SendGate,
    ): ContentMessagePayload
}

/**
 * Outgoing text lands here before it goes on the wire, so it survives process death and
 * a lost connection. An attached file waits here the same way: the picker's address is
 * stored, and the bytes go up on the attempt, not at the tap.
 *
 * A retry only happens automatically when nothing can have reached the server — the
 * session was not authorized. Once bytes are out, the answer may have been lost rather
 * than the request, and resending would duplicate the message in a real chat, so those
 * rows are marked failed and wait for the user.
 */
class OutboxRepository(
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val database: KometDatabase,
    private val chats: ChatRepository,
    private val delivery: OutboxDelivery,
    private val authorized: StateFlow<Boolean> = Api.authorized,
    private val network: StateFlow<Boolean> = MutableStateFlow(true),
    private val wake: () -> Unit = {},
) {
    private val dao = database.outbox()
    private val messages = database.messages()
    private val drainLock = Mutex()
    private val running = AtomicReference<Running?>(null)
    /**
     * Cancelled sends, kept for good (bounded): the row is deleted asynchronously, so a later
     * pass over the queue may still read it, and a mark taken by the first pass let the next
     * one send it.
     */
    private val cancelled = object : LinkedHashMap<Long, Unit>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Unit>): Boolean = size > ANSWERED_KEPT
    }

    private fun markCancelled(cid: Long) = synchronized(cancelled) { cancelled[cid] = Unit }

    private fun unmarkCancelled(cid: Long) = synchronized(cancelled) { cancelled.remove(cid) }

    private fun isCancelled(cid: Long) = synchronized(cancelled) { cid in cancelled }

    private class Running(val cid: Long, val job: Job, val gate: SendGate)

    val progress = UploadProgressStore()

    private data class Answer(val cid: Long, val time: Long)

    private val answered = object : LinkedHashMap<String, Answer>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Answer>): Boolean = size > ANSWERED_KEPT
    }

    /**
     * The client id a message waited under before the server answered it with [messageId].
     * Written BEFORE the answer is stored, so the moment the stored row shows up the list
     * already knows it is the same message as the pending one.
     */
    fun pendingCidOf(messageId: String): Long? = synchronized(answered) { answered[messageId]?.cid }

    internal fun answeredAt(cid: Long): Long? = synchronized(answered) { answered.values.firstOrNull { it.cid == cid }?.time }

    fun wasAnswered(cid: Long): Boolean = answeredAt(cid) != null

    private fun rememberAnswer(cid: Long, sent: ContentMessagePayload) {
        val id = sent.resolvedId ?: return
        synchronized(answered) { answered[id] = Answer(cid, sent.resolvedTime) }
    }

    private data class Echo(val chatId: Long, val cid: Long, val message: ContentMessagePayload)

    private fun echo(chatId: Long, message: ContentMessagePayload): Echo? {
        if (message.resolvedSender != accountId || message.resolvedId.isNullOrBlank()) return null
        val wire = message.cid.longValue() ?: return null
        if (wire == 0L || wire == Long.MIN_VALUE) return null
        return Echo(chatId, if (wire > 0) -wire else wire, message)
    }

    internal suspend fun settleEcho(chatId: Long, message: ContentMessagePayload) {
        val candidate = echo(chatId, message) ?: return
        withEchoes(listOf(candidate)) { matches -> storeMissing(matches, snapshot = false) }
    }

    internal suspend fun settleLastMessages(chats: List<ChatPayload>) {
        val candidates = chats.mapNotNull { chat ->
            val id = chat.resolvedIdOrNull ?: return@mapNotNull null
            chat.lastMessage?.let { echo(id, it) }
        }
        withEchoes(candidates) { matches -> storeMissing(matches, snapshot = true) }
    }

    internal suspend fun storeHistory(chatId: Long, rows: List<ContentMessagePayload>, store: suspend () -> Boolean): Boolean =
        withEchoes(rows.mapNotNull { echo(chatId, it) }) { store() }

    private suspend fun storeMissing(matches: List<Echo>, snapshot: Boolean): Boolean {
        if (matches.isEmpty()) return true
        val rows = matches.mapNotNull { ChatEntityMapper.toMessageEntity(it.message, accountId, it.chatId) }
        if (snapshot) {
            for (row in rows) {
                val newest = messages.newestTime(accountId, row.chatId) ?: continue
                if (newest >= row.time || row.deleted) continue
                val key = SyncKeys.historyCursor(row.chatId)
                val sync = database.syncState()
                if (sync.value(accountId, key) == null) {
                    sync.put(accountId, key, HistoryCursor(newest, row.time).encode())
                }
                HistoryGapStore(accountId, database).change(row.chatId) { it + HistoryGap(newest, row.time) }
            }
        }
        messages.insertMissing(rows)
        return true
    }

    private suspend fun withEchoes(candidates: List<Echo>, store: suspend (List<Echo>) -> Boolean): Boolean {
        if (candidates.isEmpty()) return store(emptyList())
        val entries = candidates.map { it.cid }.distinct().chunked(500).flatMap { dao.entries(accountId, it) }
        if (entries.isEmpty()) return store(emptyList())
        val byCid = entries.associateBy { it.cid }
        val matches = candidates.filter { byCid[it.cid]?.chatId == it.chatId }.distinctBy { it.cid }
        if (matches.isEmpty()) return store(emptyList())
        val settled = mutableListOf<OutboxEntity>()
        val result = database.withTransaction {
            if (!store(matches)) return@withTransaction false
            for (match in matches) {
                if (dao.delete(accountId, match.cid) == 0) continue
                rememberAnswer(match.cid, match.message)
                settled += byCid.getValue(match.cid)
            }
            true
        }
        withContext(NonCancellable) {
            for (entry in settled) {
                val current = running.get()?.takeIf { it.cid == entry.cid }
                if (current != null && current.gate.cancel()) current.job.cancel()
                progress.clear(entry.cid)
                PickedMediaStore.release(decodeAttachments(entry.attachments))
            }
        }
        return result
    }

    fun observeLatestByChat(): Flow<List<OutboxEntity>> = dao.observeLatestByChat(accountId)

    fun observeChat(chatId: Long): Flow<List<OutboxEntity>> = dao.observeChat(accountId, chatId)

    /** How many messages still wait to go out; parked failures do not count. */
    fun observeWaiting(): Flow<Int> = dao.observeWaiting(accountId)

    suspend fun hasWaitingFiles(): Boolean = dao.waitingWithFiles(accountId) > 0

    /** The files queued sends still need, kept by the staged-file sweep. */
    suspend fun referencedFiles(): Set<String> =
        dao.pending(accountId).flatMapTo(HashSet()) { PickedMediaStore.pathsOf(decodeAttachments(it.attachments)) }

    fun start() {
        scope.launch {
            authorized.collect { if (it) surviving("outbox drain") { drain() } }
        }
        scope.launch {
            network.collect { if (it && authorized.value) surviving("outbox drain") { drain() } }
        }
        scope.launch {
            if (dao.observeWaiting(accountId).first() > 0) wake()
        }
    }

    fun enqueue(
        chatId: Long,
        text: String,
        replyToId: Long? = null,
        elements: List<MessageElementPayload> = emptyList(),
        attachments: List<PendingAttachment> = emptyList(),
    ): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return null
        /**
         * Taken before the launch: one pick can enqueue several messages at once, and
         * coroutines started together do not run in the order they were started.
         */
        val cid = nextCid()
        val createdAt = System.currentTimeMillis()
        scope.launch {
            dao.upsert(
                OutboxEntity(
                    accountId = accountId,
                    cid = cid,
                    chatId = chatId,
                    text = trimmed,
                    createdAt = createdAt,
                    attempts = 0,
                    failed = false,
                    replyToId = replyToId,
                    elements = encodeElements(elements),
                    attachments = encodeAttachments(attachments),
                ),
            )
            wake()
            drain()
        }
        return cid
    }

    fun retry(cid: Long) {
        scope.launch {
            dao.requeue(accountId, cid)
            wake()
            drain()
        }
    }

    fun discard(cid: Long) {
        cancel(cid)
    }

    private suspend fun dropCancelled(cid: Long) {
        val entry = dao.entry(accountId, cid)
        dao.delete(accountId, cid)
        progress.clear(cid)
        entry?.let { PickedMediaStore.release(decodeAttachments(it.attachments)) }
    }

    /**
     * Stops a message whose files are still going up, then drops it like [discard]. Once the
     * upload is done and MSG_SEND is out the server may already hold the message, so a send
     * past that point is not cancelled — false says so.
     */
    fun cancel(cid: Long): Boolean {
        markCancelled(cid)
        val current = running.get()
        if (current == null || current.cid != cid) {
            scope.launch { dropCancelled(cid) }
            return true
        }
        if (!current.gate.cancel()) {
            unmarkCancelled(cid)
            return false
        }
        current.job.cancel()
        scope.launch {
            current.job.join()
            dropCancelled(cid)
        }
        return true
    }

    /**
     * The send is registered as running BEFORE it starts, and only then is the cancel mark
     * read: [cancel] marks first and reads the running send after, so between the two one of
     * them always sees the other. A send started first used to reach its upload unregistered,
     * and a cancel at that moment dropped the row but let the files — and then the message —
     * go out, holding the queue meanwhile.
     */
    private suspend fun drain() = drainLock.withLock {
        if (!authorized.value || !network.value) return
        for (entry in dao.pending(accountId)) {
            if (!authorized.value || !network.value) break
            if (entry.failed) continue
            val proceed = coroutineScope {
                val gate = SendGate()
                val job = async(start = CoroutineStart.LAZY) { send(entry, gate) }
                val current = Running(entry.cid, job, gate)
                running.set(current)
                if (isCancelled(entry.cid) || wasAnswered(entry.cid)) {
                    running.compareAndSet(current, null)
                    job.cancel()
                    return@coroutineScope true
                }
                try {
                    job.await()
                } catch (cancelled: CancellationException) {
                    ensureActive()
                    true
                } finally {
                    running.compareAndSet(current, null)
                }
            }
            if (!proceed) break
        }
    }

    /** False when the connection went away, so the rest of the queue waits for it too. */
    private suspend fun stored(entry: OutboxEntity, sent: ContentMessagePayload, attachments: List<PendingAttachment>) {
        rememberAnswer(entry.cid, sent)
        surviving("sent message store") {
            ChatEntityMapper.toMessageEntity(sent, accountId, entry.chatId)
                ?.let { messages.upsert(listOf(it)) }
        }
        val removed = dao.delete(accountId, entry.cid) != 0
        progress.clear(entry.cid)
        if (removed) PickedMediaStore.release(attachments)
        surviving("sent message in the list") {
            chats.applyIncomingMessage(entry.chatId, sent, incrementUnread = false)
            chats.markChatReadLocal(entry.chatId, sent.resolvedTime)
        }
    }

    /**
     * One operation for the files and the send, stopped exactly up to MSG_SEND
     * when the delivery hands over its stop; a failure that may have reached the server parks the row
     * as failed even without a connection, since repeating it could double the message.
     */
    private suspend fun send(entry: OutboxEntity, gate: SendGate): Boolean {
        val attachments = decodeAttachments(entry.attachments)
        val message = OutboxMessage(entry.chatId, entry.cid, entry.text, entry.replyToId, decodeElements(entry.elements))
        val result = runCatching {
            delivery.deliver(
                message,
                attachments,
                onProgress = { progress.report(entry.cid, it) },
                gate = gate,
            )
        }
        result.getOrNull()?.let { sent ->
            stored(entry, sent, attachments)
            return true
        }
        val failure = result.exceptionOrNull()
        if (failure is CancellationException) throw failure
        progress.clear(entry.cid)
        if (wasAnswered(entry.cid)) return true
        val unknown = (failure as? ApiException)?.unknownDelivery == true
        if (!unknown && (failure?.asApiError() == ApiError.NotConnected || !authorized.value || !network.value)) return false
        Log.w(LOG_TAG, "message ${entry.cid} was not delivered", failure)
        dao.recordAttempt(accountId, entry.cid, failed = true)
        return true
    }

    /**
     * Negative and unique per message, the client id the server echoes back. Enqueues run
     * concurrently, so two of them in the same millisecond must not collide on the key.
     */
    private fun nextCid(): Long {
        while (true) {
            val previous = lastCid.get()
            val now = -System.currentTimeMillis()
            val next = if (now >= previous) previous - 1 else now
            if (lastCid.compareAndSet(previous, next)) return next
        }
    }

    private val lastCid = AtomicLong(0L)
}

/**
 * A queued send keeps its formatting as the wire JSON, so it survives process death exactly
 * as the text does.
 */
internal fun encodeElements(elements: List<MessageElementPayload>): String? =
    if (elements.isEmpty()) null else ProtocolJson.encodeToString(elements)

internal fun decodeElements(stored: String?): List<MessageElementPayload> {
    if (stored.isNullOrEmpty()) return emptyList()
    return runCatching {
        ProtocolJson.decodeFromString<List<MessageElementPayload>>(stored)
    }.getOrDefault(emptyList())
}

private const val LOG_TAG = "Outbox"
private const val ANSWERED_KEPT = 256
