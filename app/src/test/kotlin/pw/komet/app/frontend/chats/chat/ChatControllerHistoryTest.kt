package pw.komet.app.frontend.chats.chat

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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
private const val STORED = 200

/** [pw.komet.app.backend.Api] is offline, so only already-stored history can be reached. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ChatControllerHistoryTest {
    private lateinit var database: KometDatabase
    private lateinit var session: AccountSession

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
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

    private suspend fun seed() {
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
        database.messages().upsert(
            (1..STORED).map { index ->
                ChatEntityMapper.toMessageEntity(
                    ContentMessagePayload(
                        id = JsonPrimitive("m%03d".format(index)),
                        sender = JsonPrimitive(PEER),
                        time = JsonPrimitive(index.toLong()),
                        text = "message $index",
                    ),
                    ACCOUNT,
                    CHAT,
                )!!
            },
        )
    }

    /** Answers every page with rows the cache already holds, as a real server does. */
    private fun repeatingServer() = HistorySource { _, from, backward, _ ->
        database.messages()
            .before(ACCOUNT, CHAT, from, backward)
            .map(ChatEntityMapper::toMessagePayload)
    }

    private suspend fun startedController(history: HistorySource? = null): ChatController {
        val controller = if (history == null) {
            ChatController(session, CHAT)
        } else {
            ChatController(session, CHAT, history)
        }
        controller.start()
        await { controller.messages.takeIf { it.isNotEmpty() } }
        return controller
    }

    @Test
    fun aMessageOutsideTheRenderedWindowIsBroughtIntoIt() = runTest {
        seed()
        val controller = startedController()
        assertFalse(controller.messages.any { it.id == "m001" })

        val reached = controller.jump("m001", time = 1L, from = null)

        assertTrue(reached)
        await { controller.messages.firstOrNull { it.id == "m001" } }
        assertEquals("m001", controller.scrollTarget)
    }

    @Test
    fun aMessageAlreadyOnScreenIsJustScrolledTo() = runTest {
        seed()
        val controller = startedController()
        val visible = controller.messages.last().id

        assertTrue(controller.jump(visible, time = STORED.toLong(), from = null))
        assertEquals(visible, controller.scrollTarget)
    }

    @Test
    fun aMessageThatCannotBeReachedIsReportedInsteadOfScrolledTo() = runTest {
        seed()
        val controller = startedController()

        val reached = controller.jump("m999", time = 999_999L, from = null)

        assertFalse(reached)
        assertNull(controller.scrollTarget)
    }

    @Test
    fun theSourceOfAJumpIsKeptSoTheReaderCanComeBack() = runTest {
        seed()
        val controller = startedController()
        val from = controller.messages.last().id

        controller.jump("m001", time = 1L, from = from)
        assertTrue(controller.hasReturnAnchor)
        controller.scrollHandled()

        assertEquals(from, controller.popReturnAnchor())
        assertEquals(from, controller.scrollTarget)
        assertFalse(controller.hasReturnAnchor)
        assertNull(controller.popReturnAnchor())
    }

    @Test
    fun jumpingToTheMessageYouAreOnDoesNotStackAnAnchorOntoItself() = runTest {
        seed()
        val controller = startedController()
        val here = controller.messages.last().id

        controller.jump(here, time = STORED.toLong(), from = here)

        assertFalse(controller.hasReturnAnchor)
    }

    @Test
    fun aDeletedMessageIsNotSomethingToJumpTo() = runTest {
        seed()
        val controller = startedController()
        database.messages().markDeleted(ACCOUNT, listOf("m001"))

        assertFalse(controller.jump("m001", time = 1L, from = null))
    }

    /**
     * The cache can be deeper than the rendered window. Paging used to stop at the first
     * server page that answered with rows already stored, leaving the rest unreachable.
     */
    @Test
    fun aServerPageOfAlreadyKnownRowsDoesNotEndTheHistory() = runTest {
        seed()
        val controller = startedController(repeatingServer())

        await {
            controller.loadMore()
            controller.messages.takeIf { it.size == STORED }
        }

        assertEquals("m001", controller.messages.first().id)
    }
}
