package pw.komet.app.frontend.chats.chat

import androidx.work.testing.WorkManagerTestInitHelper
import pw.komet.app.core.database.DraftEntity
import pw.komet.app.ui.format.TextFormat
import pw.komet.app.data.chats.decodeElements
import pw.komet.app.backend.protocol.MessageElementPayload
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.LoginConfigPayload
import pw.komet.app.backend.protocol.LoginResponse
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.data.chats.ChatEntityMapper

private const val ACCOUNT = 1000L
private const val PEER = 2000L
private const val CHAT = 3000L

/** [pw.komet.app.backend.Api] is offline here, so a send is queued and never reaches the wire. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ChatControllerOutboxTest {
    private lateinit var database: KometDatabase
    private lateinit var session: AccountSession

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KometDatabase::class.java,
        ).allowMainThreadQueries().build()
        session = AccountSession(ApplicationProvider.getApplicationContext(), ACCOUNT, database)
    }

    @After
    fun tearDown() = runBlocking {
        session.scope.coroutineContext.job.cancelAndJoin()
        database.close()
        Dispatchers.resetMain()
    }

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

    private suspend fun seedChat() {
        session.chats.applyLoginSnapshot(
            LoginResponse(
                chats = listOf(
                    ChatPayload(
                        id = JsonPrimitive(CHAT),
                        type = "DIALOG",
                        title = "Peer",
                        participants = mapOf(
                            ACCOUNT.toString() to JsonPrimitive(0L),
                            PEER.toString() to JsonPrimitive(0L),
                        ),
                    ),
                ),
                config = LoginConfigPayload(),
            ),
        )
    }

    /** The composer owns the text now, so a test writes it the way the keyboard would. */
    private fun ChatController.type(text: String) {
        onComposerChanged(TextFieldValue(text))
        send()
    }

    @Test
    fun anOfflineSendStaysQueuedInTheOutbox() = runTest {
        seedChat()
        val controller = ChatController(session, CHAT)

        controller.type("hello")

        val pending = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertEquals("hello", pending.text)
        assertEquals(CHAT, pending.chatId)
        assertTrue(pending.cid < 0)
    }

    /** The draft is read asynchronously; it must never land on top of what was typed. */
    @Test
    fun aStoredDraftDoesNotOverwriteWhatIsAlreadyTyped() = runTest {
        seedChat()
        database.drafts().upsert(DraftEntity(ACCOUNT, CHAT, "черновик", 1L))
        val controller = ChatController(session, CHAT)

        controller.start()
        controller.onComposerChanged(TextFieldValue("напечатано"))

        await { database.drafts().draft(ACCOUNT, CHAT)?.takeIf { it.text == "напечатано" } }
        assertEquals("напечатано", controller.composer.text)
    }

    @Test
    fun formattingPutOnTheTextTravelsWithIt() = runTest {
        seedChat()
        val controller = ChatController(session, CHAT)

        controller.onComposerChanged(TextFieldValue("bold text", TextRange(0, 4)))
        controller.toggleFormat(TextFormat.Strong)
        controller.send()

        val pending = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertEquals("bold text", pending.text)
        assertEquals(
            listOf(
                MessageElementPayload(
                    type = "STRONG",
                    from = JsonPrimitive(0),
                    length = JsonPrimitive(4),
                ),
            ),
            decodeElements(pending.elements),
        )
    }

    /** Trimming the typed text moves every offset, and the ranges have to move with it. */
    @Test
    fun formattingFollowsTheTextThroughTrimming() = runTest {
        seedChat()
        val controller = ChatController(session, CHAT)

        controller.onComposerChanged(TextFieldValue("   bold", TextRange(3, 7)))
        controller.toggleFormat(TextFormat.Strong)
        controller.send()

        val pending = await { database.outbox().pending(ACCOUNT).singleOrNull() }
        assertEquals("bold", pending.text)
        assertEquals(
            listOf(
                MessageElementPayload(
                    type = "STRONG",
                    from = JsonPrimitive(0),
                    length = JsonPrimitive(4),
                ),
            ),
            decodeElements(pending.elements),
        )
    }

    @Test
    fun aPendingMessageReappearsInAFreshController() = runTest {
        seedChat()
        ChatController(session, CHAT).type("survives restart")
        await { database.outbox().pending(ACCOUNT).takeIf { it.isNotEmpty() } }

        val restarted = ChatController(session, CHAT)
        restarted.start()

        val shown = await { restarted.messages.takeIf { it.isNotEmpty() } }
        assertEquals("survives restart", shown.single().text)
        assertTrue(shown.single().sending)
    }

    @Test
    fun storedHistoryIsShownWithoutTheNetwork() = runTest {
        seedChat()
        database.messages().upsert(
            (1..3).map { index ->
                ChatEntityMapper.toMessageEntity(
                    ContentMessagePayload(
                        id = JsonPrimitive("m$index"),
                        sender = JsonPrimitive(PEER),
                        time = JsonPrimitive(index.toLong()),
                        text = "message $index",
                    ),
                    ACCOUNT,
                    CHAT,
                )!!
            },
        )

        val controller = ChatController(session, CHAT)
        controller.start()

        val shown = await { controller.messages.takeIf { it.size == 3 } }
        assertEquals(listOf("message 1", "message 2", "message 3"), shown.map { it.text })
    }

    @Test
    fun historyAndPendingMessagesAppearTogetherInOrder() = runTest {
        seedChat()
        database.messages().upsert(
            listOf(
                ChatEntityMapper.toMessageEntity(
                    ContentMessagePayload(
                        id = JsonPrimitive("m1"),
                        sender = JsonPrimitive(PEER),
                        time = JsonPrimitive(1L),
                        text = "received",
                    ),
                    ACCOUNT,
                    CHAT,
                )!!,
            ),
        )
        val controller = ChatController(session, CHAT)
        controller.start()
        controller.type("outgoing")

        val shown = await { controller.messages.takeIf { it.size == 2 } }
        assertEquals(listOf("received", "outgoing"), shown.map { it.text })
    }
}
