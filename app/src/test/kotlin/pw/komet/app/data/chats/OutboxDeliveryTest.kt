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
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.data.contacts.ContactRepository
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PendingAttachmentKind

private const val ACCOUNT = 1000L
private const val CHAT = 7L

/** The queue over a one-step delivery, as the SDK sends: files and message in one operation. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class OutboxDeliveryTest {
    private lateinit var database: KometDatabase
    private lateinit var scope: CoroutineScope
    private val authorized = MutableStateFlow(true)
    private val delivered = mutableListOf<OutboxMessage>()
    private val letThrough = mutableListOf<Boolean>()
    private var uploadGate: CompletableDeferred<Unit>? = null
    private var sendGate: CompletableDeferred<Unit>? = null
    private var outcome: (OutboxMessage) -> ContentMessagePayload = { serverMessage("m-${it.cid}") }

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KometDatabase::class.java)
            .allowMainThreadQueries().build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() = runBlocking {
        scope.coroutineContext.job.cancelAndJoin()
        database.close()
    }

    private fun repository(delivery: OutboxDelivery? = null): OutboxRepository {
        val contacts = ContactRepository(scope, ACCOUNT, database, source = unused())
        val chats = ChatRepository(scope, ACCOUNT, contacts, database, source = unused(), readMarks = unused())
        return OutboxRepository(
            scope = scope,
            accountId = ACCOUNT,
            database = database,
            chats = chats,
            delivery = delivery ?: OutboxDelivery { message, attachments, onProgress, gate ->
                synchronized(delivered) { delivered.add(message) }
                if (attachments.isNotEmpty()) {
                    onProgress(attachments.map { 0.5f })
                    uploadGate?.await()
                }
                val through = gate.proceed()
                synchronized(letThrough) { letThrough.add(through) }
                if (!through) throw CancellationException("cancelled")
                sendGate?.await()
                outcome(message)
            },
            authorized = authorized,
        ).also { it.start() }
    }

    private fun serverMessage(id: String) = ContentMessagePayload(
        id = JsonPrimitive(id),
        sender = JsonPrimitive(ACCOUNT),
        time = JsonPrimitive(500L),
        text = "sent",
    )

    private suspend fun <T : Any> await(block: suspend () -> T?): T = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            var value = block()
            while (value == null) {
                delay(20)
                value = block()
            }
            value
        }
    }

    private suspend fun awaitEmpty() = await { if (database.outbox().pending(ACCOUNT).isEmpty()) Unit else null }

    private fun photo() = PendingAttachment(kind = PendingAttachmentKind.PHOTO, uri = "file:///a.jpg", name = "a.jpg")

    @Test
    fun aDeliveredMessageIsStoredAndLeavesTheQueue() = runTest {
        val outbox = repository()

        outbox.enqueue(CHAT, "hello", replyToId = 5L)

        await { synchronized(delivered) { delivered.firstOrNull() } }
        awaitEmpty()
        assertEquals("m-${delivered.single().cid}", database.messages().latest(ACCOUNT, CHAT, 10).single().id)
        assertEquals(5L, delivered.single().replyToId)
    }

    @Test
    fun aSendThatMayHaveReachedTheServerIsParkedEvenWhenTheConnectionWent() = runTest {
        val outbox = repository()
        outcome = { throw ApiException(ApiError.NotConnected, unknownDelivery = true) }

        outbox.enqueue(CHAT, "maybe sent")

        val entry = await { database.outbox().pending(ACCOUNT).singleOrNull()?.takeIf { it.failed } }
        assertEquals(1, entry.attempts)
        withContext(Dispatchers.Default) { delay(300) }
        assertEquals(1, synchronized(delivered) { delivered.size })
    }

    @Test
    fun aSendThatSurelyDidNotGoOutWaitsForTheConnection() = runTest {
        val outbox = repository()
        outcome = { throw ApiException(ApiError.NotConnected) }

        outbox.enqueue(CHAT, "not yet")

        await { synchronized(delivered) { delivered.firstOrNull() } }
        withContext(Dispatchers.Default) { delay(200) }
        val entry = database.outbox().pending(ACCOUNT).single()
        assertFalse(entry.failed)
    }

    @Test
    fun cancellingWhileFilesGoUpStopsTheDeliveryBeforeItSends() = runTest {
        val outbox = repository()
        uploadGate = CompletableDeferred()

        outbox.enqueue(CHAT, "", attachments = listOf(photo()))
        await { synchronized(delivered) { delivered.singleOrNull() } }
        val cid = database.outbox().pending(ACCOUNT).single().cid

        assertTrue(outbox.cancel(cid))
        uploadGate?.complete(Unit)
        awaitEmpty()
        assertTrue(database.messages().latest(ACCOUNT, CHAT, 10).isEmpty())
        assertTrue(synchronized(letThrough) { letThrough.none { it } })
    }

    /** As the SDK's `cancelSend`: the stop answers whether the message will surely not go out. */
    private fun exact(stops: Boolean) = OutboxDelivery { message, _, _, gate ->
        val stopped = CompletableDeferred<Unit>()
        gate.stopWith { stops.also { if (it) stopped.complete(Unit) } }
        synchronized(delivered) { delivered.add(message) }
        while (!stopped.isCompleted && sendGate?.isCompleted == false) delay(10)
        if (stopped.isCompleted) throw CancellationException("stopped before MSG_SEND")
        outcome(message)
    }

    @Test
    fun anExactStopIsAskedAndAMessageItKeptBackIsDropped() = runTest {
        sendGate = CompletableDeferred()
        val outbox = repository(exact(stops = true))

        outbox.enqueue(CHAT, "stop me")
        await { synchronized(delivered) { delivered.singleOrNull() } }
        val cid = database.outbox().pending(ACCOUNT).single().cid

        assertTrue(outbox.cancel(cid))
        awaitEmpty()
        assertTrue(database.messages().latest(ACCOUNT, CHAT, 10).isEmpty())
    }

    @Test
    fun aStopThatCameTooLateRefusesTheCancelAndTheMessageIsKept() = runTest {
        sendGate = CompletableDeferred()
        val outbox = repository(exact(stops = false))

        outbox.enqueue(CHAT, "already gone")
        await { synchronized(delivered) { delivered.singleOrNull() } }
        val cid = database.outbox().pending(ACCOUNT).single().cid

        assertFalse(outbox.cancel(cid))
        sendGate?.complete(Unit)
        awaitEmpty()
        assertEquals(1, database.messages().latest(ACCOUNT, CHAT, 10).size)
    }

    @Test
    fun onceTheFilesAreUpTheSendIsNotCancelled() = runTest {
        val outbox = repository()
        sendGate = CompletableDeferred()

        outbox.enqueue(CHAT, "", attachments = listOf(photo()))
        await { synchronized(letThrough) { letThrough.singleOrNull() } }
        val cid = database.outbox().pending(ACCOUNT).single().cid

        assertFalse(outbox.cancel(cid))
        sendGate?.complete(Unit)
        awaitEmpty()
        assertEquals(1, database.messages().latest(ACCOUNT, CHAT, 10).size)
    }
}
