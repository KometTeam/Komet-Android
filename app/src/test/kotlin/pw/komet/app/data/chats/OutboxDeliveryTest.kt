package pw.komet.app.data.chats

import pw.komet.app.testing.unused
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kolibri.sdk.KolibriException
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.LoginResponse
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.sdk.sdkFailure
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.data.contacts.ContactRepository
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PendingAttachmentKind
import java.io.File

private const val ACCOUNT = 1000L
private const val CHAT = 7L

/** The queue over a one-step delivery, as the SDK sends: files and message in one operation. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class OutboxDeliveryTest {
    private lateinit var database: KometDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var chats: ChatRepository
    private lateinit var outbox: OutboxRepository
    private val authorized = MutableStateFlow(true)
    private val network = MutableStateFlow(true)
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
        chats = ChatRepository(scope, ACCOUNT, contacts, database, source = unused(), readMarks = unused(), outbox = { outbox })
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
            network = network,
        ).also {
            outbox = it
            it.start()
        }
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
    fun aProtocolFailureStaysParkedUntilTheServersOwnEchoArrives() = runTest {
        outcome = {
            network.value = false
            throw sdkFailure(KolibriException("protocol", "", "confirmed", null, "ksdk_messages_send_draft"))
        }
        val queue = repository()
        val cid = requireNotNull(queue.enqueue(CHAT, "https://max.ru/joincall/test"))
        val parked = await { database.outbox().entry(ACCOUNT, cid)?.takeIf { it.failed } }
        assertEquals(1, parked.attempts)
        network.value = true
        val echo = serverMessage("echo").copy(cid = JsonPrimitive(-cid), text = parked.text)
        chats.onMessagePush(ServerPush.Message(CHAT, echo))
        chats.onMessagePush(ServerPush.Message(CHAT, echo))
        assertNull(database.outbox().entry(ACCOUNT, cid))
        assertEquals("echo", database.messages().latest(ACCOUNT, CHAT, 10).single().id)
        assertEquals(cid, queue.pendingCidOf("echo"))
        assertEquals(500L, queue.answeredAt(cid))
        assertEquals(listOf(cid), synchronized(delivered) { delivered.map { it.cid } })
    }

    @Test
    fun onlyAMatchingOwnMessageSettlesAndReleasesStagedFiles() = runTest {
        network.value = false
        val queue = repository()
        val cache = ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir
        val dir = File(cache, "outbox-media").apply { mkdirs() }
        val image = File.createTempFile("photo", ".jpg", dir)
        val thumb = File.createTempFile("thumb", ".jpg", dir)
        val attachment = photo().copy(uri = image.toURI().toString(), thumbnailUri = thumb.toURI().toString())
        val cid = requireNotNull(queue.enqueue(CHAT, "", attachments = listOf(attachment)))
        await { database.outbox().entry(ACCOUNT, cid) }
        val echo = serverMessage("photo").copy(cid = JsonPrimitive(cid.toString()))
        queue.settleEcho(CHAT + 1, echo)
        queue.settleEcho(CHAT, echo.copy(sender = JsonPrimitive(ACCOUNT + 1)))
        queue.settleEcho(CHAT, echo.copy(cid = JsonPrimitive(cid - 1)))
        queue.settleEcho(CHAT, echo.copy(id = null))
        queue.settleEcho(CHAT, echo.copy(cid = null))
        assertEquals(cid, database.outbox().pending(ACCOUNT).single().cid)
        assertNull(queue.pendingCidOf("photo"))
        assertTrue(image.exists() && thumb.exists())
        queue.settleEcho(CHAT, echo)
        assertNull(database.outbox().entry(ACCOUNT, cid))
        assertFalse(image.exists() || thumb.exists())
        assertEquals(cid, queue.pendingCidOf("photo"))
        assertTrue(synchronized(delivered) { delivered.isEmpty() })
    }

    @Test
    fun loginSettlesTheLastMessageWithoutSkippingTheInterveningHistory() = runTest {
        network.value = false
        val queue = repository()
        val cid = requireNotNull(queue.enqueue(CHAT, "last"))
        await { database.outbox().entry(ACCOUNT, cid) }
        val previous = serverMessage("1").copy(time = JsonPrimitive(1))
        database.messages().upsert(listOf(requireNotNull(ChatEntityMapper.toMessageEntity(previous, ACCOUNT, CHAT))))
        val echo = serverMessage("2").copy(cid = JsonPrimitive(-cid))
        val chat = ChatPayload(id = JsonPrimitive(CHAT), type = "CHAT", lastMessage = echo)
        chats.applyLoginSnapshot(LoginResponse(chats = listOf(chat)))
        assertNull(database.outbox().entry(ACCOUNT, cid))
        assertEquals(cid, queue.pendingCidOf("2"))
        assertEquals(listOf("2", "1"), database.messages().latest(ACCOUNT, CHAT, 10).map { it.id })
        assertEquals(HistoryCursor(1, 500).encode(), database.syncState().value(ACCOUNT, SyncKeys.historyCursor(CHAT)))
        assertEquals(listOf(HistoryGap(1, 500)), HistoryGapStore(ACCOUNT, database).gaps(CHAT))
    }

    @Test
    fun onlyACommittedCatchUpPageSettlesAFailedSend() = runTest {
        network.value = false
        val queue = repository()
        val cid = requireNotNull(queue.enqueue(CHAT, "history"))
        await { database.outbox().entry(ACCOUNT, cid) }
        database.outbox().recordAttempt(ACCOUNT, cid, failed = true)
        val previous = serverMessage("1").copy(time = JsonPrimitive(1))
        database.messages().upsert(listOf(requireNotNull(ChatEntityMapper.toMessageEntity(previous, ACCOUNT, CHAT))))
        val echo = serverMessage("2").copy(cid = JsonPrimitive(cid))
        var open: Long? = null
        val source = CatchUpSource { _, _, _ ->
            open = CHAT
            HistoryPage(listOf(echo), 500, "complete")
        }
        val gaps = HistoryGapStore(ACCOUNT, database)
        val cursor = HistoryCursor(1, 500)
        val head = HistoryHead(500, "2")
        HistoryCatchUp(ACCOUNT, database, gaps, source, queue) { open }.recover(CHAT, cursor, head)
        assertTrue(requireNotNull(database.outbox().entry(ACCOUNT, cid)).failed)
        assertNull(queue.pendingCidOf("2"))
        HistoryCatchUp(ACCOUNT, database, gaps, source, queue) { null }.recover(CHAT, cursor, head)
        assertNull(database.outbox().entry(ACCOUNT, cid))
        assertEquals(cid, queue.pendingCidOf("2"))
        assertEquals("2", database.messages().latest(ACCOUNT, CHAT, 10).first().id)
    }

    @Test
    fun aReconnectDoesNotStartAnotherDeliveryWhileTheSdkIsWaiting() = runTest {
        network.value = false
        sendGate = CompletableDeferred()
        val outbox = repository(exact(stops = true))
        val first = requireNotNull(outbox.enqueue(CHAT, "first"))
        await { database.outbox().entry(ACCOUNT, first) }
        assertTrue(synchronized(delivered) { delivered.isEmpty() })
        network.value = true
        await { synchronized(delivered) { delivered.singleOrNull() } }
        authorized.value = false
        network.value = false
        val second = requireNotNull(outbox.enqueue(CHAT, "second"))
        await { database.outbox().entry(ACCOUNT, second) }
        assertFalse(requireNotNull(database.outbox().entry(ACCOUNT, first)).failed)
        network.value = true
        authorized.value = true
        sendGate?.complete(Unit)
        awaitEmpty()
        assertEquals(listOf(first, second), synchronized(delivered) { delivered.map { it.cid } })
    }

    @Test
    fun cancellationStillWorksAfterTheSdkReturnsFromSendingToWaiting() = runTest {
        val waiting = CompletableDeferred<Unit>()
        val outbox = repository(OutboxDelivery { message, _, report, gate ->
            report(listOf(1f))
            gate.stopWith({ Unit }) { waiting.isCompleted }
            synchronized(delivered) { delivered.add(message) }
            kotlinx.coroutines.awaitCancellation()
        })
        val cid = requireNotNull(outbox.enqueue(CHAT, "", attachments = listOf(photo())))
        await { synchronized(delivered) { delivered.singleOrNull() } }
        assertFalse(outbox.cancel(cid))
        network.value = false
        authorized.value = false
        waiting.complete(Unit)
        assertTrue(outbox.cancel(cid))
        awaitEmpty()
        assertTrue(database.messages().latest(ACCOUNT, CHAT, 10).isEmpty())
        assertTrue(outbox.progress.slots.value.isEmpty())
    }

    @Test
    fun discardingAPendingRowMustStopItsOperationBeforeDroppingIt() = runTest {
        val stopped = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val outbox = repository(OutboxDelivery { _, _, _, gate ->
            gate.stopWith({ stopped }) { signal -> signal.complete(Unit) }
            started.complete(Unit)
            kotlinx.coroutines.awaitCancellation()
        })
        val cid = requireNotNull(outbox.enqueue(CHAT, "waiting"))
        await { Unit.takeIf { started.isCompleted } }
        outbox.discard(cid)
        awaitEmpty()
        assertTrue(stopped.isCompleted)
    }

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
        gate.stopWith({ stopped }) { signal -> stops.also { if (it) signal.complete(Unit) } }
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
