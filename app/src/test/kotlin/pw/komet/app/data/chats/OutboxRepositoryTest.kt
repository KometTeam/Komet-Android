package pw.komet.app.data.chats

import pw.komet.app.testing.unused
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlinx.serialization.json.JsonPrimitive
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.backend.protocol.OutgoingAttachment
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.OutboxEntity
import pw.komet.app.data.contacts.ContactRepository
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PendingAttachmentKind
import pw.komet.app.data.media.decodeAttachments

private const val ACCOUNT = 1000L
private const val CHAT = 7L

/** The delivery is faked as an upload then a send, so each failure kind can be aimed at the queue exactly. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class OutboxRepositoryTest {
    private lateinit var database: KometDatabase
    private lateinit var scope: CoroutineScope
    private val authorized = MutableStateFlow(false)
    private val network = MutableStateFlow(true)
    private var outcome: (Long) -> ContentMessagePayload? = { throw ApiException(ApiError.NotConnected) }
    private val attempted = mutableListOf<Long>()
    private val replies = mutableListOf<Long?>()
    private val sentElements = mutableListOf<List<MessageElementPayload>>()
    private val sentAttaches = mutableListOf<List<OutgoingAttachment>>()
    private val uploaded = mutableListOf<List<PendingAttachment>>()
    private var uploadGate: CompletableDeferred<Unit>? = null
    private var sendGate: CompletableDeferred<Unit>? = null
    private var uploadOutcome: (List<PendingAttachment>) -> List<OutgoingAttachment> = { list ->
        list.mapIndexed { index, _ -> OutgoingAttachment.photo("token-$index") }
    }

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KometDatabase::class.java,
        ).allowMainThreadQueries().build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() = runBlocking {
        scope.coroutineContext.job.cancelAndJoin()
        database.close()
    }

    private fun repository(): OutboxRepository {
        val contacts = ContactRepository(scope, ACCOUNT, database, source = unused())
        val chats = ChatRepository(scope, ACCOUNT, contacts, database, source = unused(), readMarks = unused())
        return OutboxRepository(
            scope = scope,
            accountId = ACCOUNT,
            database = database,
            chats = chats,
            delivery = { message, attachments, onProgress, gate ->
                val attaches = if (attachments.isEmpty()) {
                    emptyList()
                } else {
                    synchronized(uploaded) { uploaded.add(attachments) }
                    onProgress(attachments.map { 0.5f })
                    uploadGate?.await()
                    uploadOutcome(attachments)
                }
                if (!gate.proceed()) throw CancellationException("stopped before the send")
                synchronized(attempted) { attempted.add(message.cid) }
                synchronized(replies) { replies.add(message.replyToId) }
                synchronized(sentElements) { sentElements.add(message.elements) }
                synchronized(sentAttaches) { sentAttaches.add(attaches) }
                sendGate?.await()
                outcome(message.cid) ?: throw ApiException(ApiError.MalformedResponse)
            },
            authorized = authorized,
            network = network,
        )
    }

    private fun serverMessage(id: String, text: String) = ContentMessagePayload(
        id = JsonPrimitive(id),
        sender = JsonPrimitive(ACCOUNT),
        time = JsonPrimitive(500L),
        text = text,
    )

    private suspend fun <T : Any> await(block: suspend () -> T?): T =
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                var value = block()
                while (value == null) {
                    delay(20)
                    value = block()
                }
                value
            }
        }

    /** An empty queue alone proves nothing right after an enqueue: the row may not be written yet. */
    private suspend fun awaitSentAndCleared() = await {
        val sent = synchronized(attempted) { attempted.isNotEmpty() }
        if (sent && database.outbox().pending(ACCOUNT).isEmpty()) Unit else null
    }

    @Test
    fun theListObservesOnlyEachChatsNewestSendIncludingFailuresAndBreaksTiesByNegativeCid() = runTest {
        val outbox = repository()
        val first = OutboxEntity(ACCOUNT, -1L, CHAT, "first", 10L, 0, false, null, null, null)
        val newest = first.copy(cid = -2L, text = "last", failed = true)
        val saved = first.copy(chatId = 0L, cid = -3L, createdAt = 20L)
        val dao = database.outbox()
        dao.upsert(newest)
        dao.upsert(first)
        dao.upsert(saved)
        dao.upsert(first.copy(cid = -4L, createdAt = 5L))
        dao.upsert(first.copy(accountId = ACCOUNT + 1, createdAt = 100L))
        assertEquals(setOf(newest, saved), outbox.observeLatestByChat().first().toSet())
        dao.delete(ACCOUNT, newest.cid)
        assertEquals(setOf(first, saved), outbox.observeLatestByChat().first().toSet())
    }

    @Test
    fun anOfflineSessionLeavesTheMessageQueuedAndUntouched() = runTest {
        val outbox = repository()

        outbox.enqueue(CHAT, "queued offline")

        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertEquals("queued offline", entry.text)
        assertFalse(entry.failed)
        assertEquals(0, entry.attempts)
        assertTrue("nothing may reach the wire while offline", attempted.isEmpty())
    }

    @Test
    fun formattingWaitsInTheQueueWithTheTextAndReachesTheWire() = runTest {
        val outbox = repository()
        val bold = listOf(
            MessageElementPayload(
                type = "STRONG",
                from = JsonPrimitive(0),
                length = JsonPrimitive(4),
            ),
        )

        outbox.enqueue(CHAT, "bold offline", elements = bold)
        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertEquals(bold, decodeElements(entry.elements))

        outcome = { serverMessage("m1", "bold offline") }
        authorized.value = true
        outbox.start()

        await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        assertEquals(listOf(bold), sentElements)
    }

    @Test
    fun anUnformattedMessageStoresNoElements() = runTest {
        val outbox = repository()

        outbox.enqueue(CHAT, "plain")

        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertNull(entry.elements)
    }

    @Test
    fun comingBackOnlineSendsWhatWasQueuedOffline() = runTest {
        val outbox = repository()
        outbox.enqueue(CHAT, "written offline")
        await { database.outbox().pending(ACCOUNT).singleOrNull() }

        outcome = { serverMessage("m1", "written offline") }
        authorized.value = true
        outbox.start()

        await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        assertEquals("written offline", database.messages().latest(ACCOUNT, CHAT, 10).single().text)
    }

    @Test
    fun aLostAnswerParksTheMessageInsteadOfResendingIt() = runTest {
        val outbox = repository()
        outcome = { throw ApiException(ApiError.Timeout) }
        authorized.value = true
        outbox.start()

        outbox.enqueue(CHAT, "answer never came")

        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull()?.takeIf { it.failed } }
        assertEquals(1, entry.attempts)
        assertEquals(1, attempted.size)

        withContext(Dispatchers.Default) { delay(300) }
        assertEquals("a parked message must never resend on its own", 1, attempted.size)
    }

    @Test
    fun retryReusesTheSameClientIdSoTheServerCanDeduplicate() = runTest {
        val outbox = repository()
        outcome = { throw ApiException(ApiError.Timeout) }
        authorized.value = true
        outbox.start()
        outbox.enqueue(CHAT, "attempted")
        val failed = await { database.outbox().pending(ACCOUNT).singleOrNull()?.takeIf { it.failed } }

        outcome = { serverMessage("m1", "attempted") }
        outbox.retry(failed.cid)

        await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        assertEquals(listOf(failed.cid, failed.cid), attempted)
    }

    @Test
    fun aSuccessfulSendClearsTheQueueAndUpdatesTheChat() = runTest {
        val outbox = repository()
        outcome = { serverMessage("m1", "hello") }
        authorized.value = true
        outbox.start()

        outbox.enqueue(CHAT, "hello")

        awaitSentAndCleared()
        val stored = database.messages().latest(ACCOUNT, CHAT, 10).single()
        assertEquals("m1", stored.id)
        assertEquals("hello", stored.text)
    }

    @Test
    fun discardingRemovesTheMessage() = runTest {
        val outbox = repository()
        outbox.enqueue(CHAT, "unwanted")
        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull() }

        outbox.discard(entry.cid)

        await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        assertTrue(database.outbox().pending(ACCOUNT).isEmpty())
    }

    @Test
    fun everyQueuedMessageKeepsItsOwnClientId() = runTest {
        val outbox = repository()
        authorized.value = false

        outbox.enqueue(CHAT, "first")
        outbox.enqueue(CHAT, "second")
        outbox.enqueue(CHAT, "third")

        val pending = await { database.outbox().pending(ACCOUNT).takeIf { it.size == 3 } }
        assertEquals(3, pending.map { it.cid }.toSet().size)
        assertTrue(pending.all { it.cid < 0 })
    }

    @Test
    fun aQueuedReplyKeepsItsTargetUntilItIsSent() = runTest {
        val outbox = repository()
        outbox.enqueue(CHAT, "answering", replyToId = 4242L)

        val queued = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertEquals(4242L, queued.replyToId)

        outcome = { serverMessage("m1", "answering") }
        authorized.value = true
        outbox.start()

        await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        assertEquals(listOf<Long?>(4242L), replies)
    }

    @Test
    fun blankTextIsNotQueued() = runTest {
        val outbox = repository()

        outbox.enqueue(CHAT, "   ")

        withContext(Dispatchers.Default) { delay(200) }
        assertTrue(database.outbox().pending(ACCOUNT).isEmpty())
    }

    @Test
    fun aQueuedMessageOutlivesTheRepositoryThatCreatedIt() = runTest {
        repository().enqueue(CHAT, "survives")
        await { database.outbox().pending(ACCOUNT).singleOrNull() }

        assertEquals("survives", database.outbox().pending(ACCOUNT).single().text)
    }

    @Test
    fun aPickedPhotoWaitsInTheQueueAndGoesUpBeforeTheMessage() = runTest {
        val outbox = repository()
        outbox.enqueue(CHAT, "look", attachments = listOf(photo("file:///tmp/a.jpg")))

        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertEquals(listOf(photo("file:///tmp/a.jpg")), decodeAttachments(entry.attachments))
        assertTrue("nothing may be uploaded while offline", uploaded.isEmpty())

        outcome = { serverMessage("m1", "look") }
        authorized.value = true
        outbox.start()

        await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        assertEquals(listOf(listOf(photo("file:///tmp/a.jpg"))), uploaded)
        assertEquals(listOf(listOf(OutgoingAttachment.photo("token-0"))), sentAttaches)
    }

    @Test
    fun aMessageWithNoAttachmentsNeverTouchesTheUploader() = runTest {
        val outbox = repository()
        outcome = { serverMessage("m1", "plain") }
        authorized.value = true
        outbox.start()

        outbox.enqueue(CHAT, "plain")

        awaitSentAndCleared()
        assertTrue(uploaded.isEmpty())
        assertEquals(listOf(emptyList<OutgoingAttachment>()), sentAttaches)
    }

    @Test
    fun aFailedUploadParksTheMessageWithoutSendingIt() = runTest {
        val outbox = repository()
        uploadOutcome = { throw ApiException(ApiError.Timeout) }
        authorized.value = true
        outbox.start()

        outbox.enqueue(CHAT, "", attachments = listOf(photo("file:///tmp/a.jpg")))

        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull()?.takeIf { it.failed } }
        assertEquals(1, entry.attempts)
        assertTrue("a message whose photo never landed must not be sent", attempted.isEmpty())
    }

    @Test
    fun aDroppedConnectionDuringTheUploadLeavesTheMessageQueued() = runTest {
        val outbox = repository()
        uploadOutcome = { throw ApiException(ApiError.NotConnected) }
        authorized.value = true
        outbox.start()

        outbox.enqueue(CHAT, "", attachments = listOf(photo("file:///tmp/a.jpg")))
        await { if (uploaded.isNotEmpty()) Unit else null }

        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertFalse("a lost connection is not the message's fault", entry.failed)
        assertEquals(0, entry.attempts)
    }

    /** A lost network breaks the CDN stream, not the session: the message still waits for it. */
    @Test
    fun anUploadThatFailsWithTheNetworkGoneWaitsForItInsteadOfFailing() = runTest {
        val outbox = repository()
        uploadOutcome = {
            network.value = false
            throw java.io.IOException("connection reset")
        }
        authorized.value = true
        outbox.start()

        outbox.enqueue(CHAT, "", attachments = listOf(photo("file:///tmp/a.jpg")))
        await { if (uploaded.isNotEmpty()) Unit else null }

        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertFalse(entry.failed)
        assertEquals(0, entry.attempts)

        uploadOutcome = { list -> list.mapIndexed { index, _ -> OutgoingAttachment.photo("token-$index") } }
        outcome = { serverMessage("m1", "") }
        network.value = true

        val drained = await { database.outbox().pending(ACCOUNT).takeIf { it.isEmpty() } }
        assertTrue(drained.isEmpty())
    }

    @Test
    fun progressIsReportedWhileTheUploadRunsAndForgottenWhenItIsAnswered() = runTest {
        val outbox = repository()
        outcome = { throw ApiException(ApiError.Timeout) }
        authorized.value = true
        outbox.start()

        outbox.enqueue(CHAT, "", attachments = listOf(photo("a"), photo("b")))
        val failed = await { database.outbox().pending(ACCOUNT).singleOrNull()?.takeIf { it.failed } }
        assertTrue(
            "a parked message shows no ring",
            failed.cid !in outbox.progress.slots.value,
        )

        outcome = { serverMessage("m1", "") }
        outbox.retry(failed.cid)
        await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        assertTrue(outbox.progress.slots.value.isEmpty())
    }

    @Test
    fun cancellingWhileFilesGoUpDropsTheMessageAndTheQueueMovesOn() = runTest {
        val outbox = repository()
        uploadGate = CompletableDeferred()
        outcome = { serverMessage("m-$it", "after") }
        authorized.value = true
        outbox.start()

        outbox.enqueue(CHAT, "", attachments = listOf(photo("file:///cancelled.jpg")))
        await { synchronized(uploaded) { uploaded.singleOrNull() } }
        val cid = database.outbox().pending(ACCOUNT).single().cid

        assertTrue(outbox.cancel(cid))
        await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        assertTrue("a cancelled upload must never reach MSG_SEND", attempted.isEmpty())

        outbox.enqueue(CHAT, "after")
        awaitSentAndCleared()
        assertEquals(1, attempted.size)
    }

    /** A cancel landing as the send starts must neither let the message out nor stall the queue. */
    @Test
    fun aCancelRacingTheStartNeverSendsAndNeverStallsTheQueue() = runTest {
        val outbox = repository()
        uploadGate = CompletableDeferred()
        outcome = { serverMessage("m-$it", "after") }
        authorized.value = true
        outbox.start()

        repeat(40) { round ->
            val cid = requireNotNull(outbox.enqueue(CHAT, "", attachments = listOf(photo("file:///race-$round.jpg"))))
            await { if (database.outbox().pending(ACCOUNT).any { it.cid == cid }) Unit else null }
            if (round % 2 == 1) withContext(Dispatchers.Default) { delay((round % 5).toLong()) }
            assertTrue(outbox.cancel(cid))
            await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        }
        assertTrue("a cancelled upload must never reach MSG_SEND", synchronized(attempted) { attempted.isEmpty() })

        outbox.enqueue(CHAT, "after")
        awaitSentAndCleared()
        assertEquals(1, synchronized(attempted) { attempted.size })
    }

    @Test
    fun aSendAlreadyOnTheWireIsNotCancelled() = runTest {
        val outbox = repository()
        sendGate = CompletableDeferred()
        outcome = { serverMessage("m-$it", "") }
        authorized.value = true
        outbox.start()

        outbox.enqueue(CHAT, "", attachments = listOf(photo("file:///sent.jpg")))
        await { synchronized(attempted) { attempted.singleOrNull() } }
        val cid = database.outbox().pending(ACCOUNT).single().cid

        assertFalse("the server may already hold it", outbox.cancel(cid))
        sendGate?.complete(Unit)
        await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }
        assertEquals(1, database.messages().latest(ACCOUNT, CHAT, 10).size)
    }

    private fun photo(uri: String) = PendingAttachment(
        kind = PendingAttachmentKind.PHOTO,
        uri = uri,
        name = "a.jpg",
    )
}
