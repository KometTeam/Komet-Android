package pw.komet.app.data.chats

import pw.komet.app.core.coroutines.surviving
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.backend.Api
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.isNotReady
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.OutboxEntity
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.UploadProgressStore
import pw.komet.app.data.media.decodeAttachments
import pw.komet.app.data.media.encodeAttachments
import java.util.concurrent.atomic.AtomicInteger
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
interface SendGate {
    fun stopWith(stop: () -> Boolean)

    fun proceed(): Boolean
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

    /**
     * A send is either stopped or let through to MSG_SEND, decided by one compare-and-set: a flag
     * read by the cancel and written by the send let both win, the row dropped as cancelled and
     * the message sent all the same.
     */
    private class Running(val cid: Long, val job: Job) {
        val stage = AtomicInteger(STAGE_UPLOADING)

        /** The delivery's exact stop, guarded by this object together with the stop of a cancel. */
        var stopper: (() -> Boolean)? = null
    }

    val progress = UploadProgressStore()

    private val answered = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>): Boolean = size > ANSWERED_KEPT
    }

    /**
     * The client id a message waited under before the server answered it with [messageId].
     * Written BEFORE the answer is stored, so the moment the stored row shows up the list
     * already knows it is the same message as the pending one.
     */
    fun pendingCidOf(messageId: String): Long? = synchronized(answered) { answered[messageId] }

    fun wasAnswered(cid: Long): Boolean = synchronized(answered) { cid in answered.values }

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
        scope.launch {
            val entry = dao.entry(accountId, cid)
            dao.delete(accountId, cid)
            progress.clear(cid)
            entry?.let { PickedMediaStore.release(decodeAttachments(it.attachments)) }
        }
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
            discard(cid)
            return true
        }
        val stopped = synchronized(current) {
            val stop = current.stopper
            when {
                stop == null -> current.stage.compareAndSet(STAGE_UPLOADING, STAGE_STOPPED)
                stop() -> true.also { current.stage.set(STAGE_STOPPED) }
                else -> false.also { current.stage.compareAndSet(STAGE_UPLOADING, STAGE_SENDING) }
            }
        }
        if (!stopped) {
            unmarkCancelled(cid)
            return current.stage.get() == STAGE_STOPPED
        }
        scope.launch {
            current.job.cancelAndJoin()
            discard(cid)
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
        if (!authorized.value) return
        for (entry in dao.pending(accountId)) {
            if (entry.failed) continue
            val proceed = coroutineScope {
                val job = async(start = CoroutineStart.LAZY) { send(entry) }
                val current = Running(entry.cid, job)
                running.set(current)
                if (isCancelled(entry.cid)) {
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
        sent.resolvedId?.let { id -> synchronized(answered) { answered[id] = entry.cid } }
        surviving("sent message store") {
            ChatEntityMapper.toMessageEntity(sent, accountId, entry.chatId)
                ?.let { messages.upsert(listOf(it)) }
        }
        dao.delete(accountId, entry.cid)
        progress.clear(entry.cid)
        PickedMediaStore.release(attachments)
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
    private suspend fun send(entry: OutboxEntity): Boolean {
        val attachments = decodeAttachments(entry.attachments)
        val current = running.get()?.takeIf { it.cid == entry.cid }
        val message = OutboxMessage(entry.chatId, entry.cid, entry.text, entry.replyToId, decodeElements(entry.elements))
        val result = runCatching {
            delivery.deliver(
                message,
                attachments,
                onProgress = { progress.report(entry.cid, it) },
                gate = object : SendGate {
                    override fun stopWith(stop: () -> Boolean) {
                        current ?: return
                        synchronized(current) {
                            current.stopper = stop
                            if (current.stage.get() == STAGE_STOPPED) stop()
                        }
                    }

                    override fun proceed(): Boolean = current == null || current.stage.compareAndSet(STAGE_UPLOADING, STAGE_SENDING)
                },
            )
        }
        result.getOrNull()?.let { sent ->
            stored(entry, sent, attachments)
            return true
        }
        val failure = result.exceptionOrNull()
        if (failure is CancellationException) throw failure
        progress.clear(entry.cid)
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
private const val STAGE_UPLOADING = 0
private const val STAGE_SENDING = 1
private const val STAGE_STOPPED = 2
