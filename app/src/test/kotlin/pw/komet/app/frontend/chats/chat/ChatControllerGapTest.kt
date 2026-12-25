package pw.komet.app.frontend.chats.chat

import androidx.lifecycle.viewModelScope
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
import pw.komet.app.data.chats.HistoryGap

private const val ACCOUNT = 1000L
private const val PEER = 2000L
private const val CHAT = 3000L
private const val SERVER_TOTAL = 300

/** Message n has id "m<n>" and time n; the newest is [SERVER_TOTAL]. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ChatControllerGapTest {
    private lateinit var database: KometDatabase
    private lateinit var session: AccountSession

    /**
     * Every controller a test makes. They are ViewModels nobody clears, so their collectors kept
     * waking on Room's threads and dispatching to Main while the next test was setting it —
     * "Dispatchers.Main is used concurrently with setting it" now and then. They are stopped
     * before Main is reset.
     */
    private val controllers = mutableListOf<ChatController>()

    private fun controller(source: HistorySource = server) = ChatController(session, CHAT, source).also { controllers += it }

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
        controllers.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() }
        controllers.clear()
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

    private fun payload(index: Int) = ContentMessagePayload(
        id = JsonPrimitive("m$index"),
        sender = JsonPrimitive(PEER),
        time = JsonPrimitive(index.toLong()),
        text = "message $index",
    )

    /** Serves a real history: [backward] rows older than `from`, [forward] rows from it on. */
    private val server = HistorySource { _, from, backward, forward ->
        val all = (1..SERVER_TOTAL).map(::payload)
        val older = all.filter { it.resolvedTime < from }.takeLast(backward)
        val newer = all.filter { it.resolvedTime >= from }.take(forward)
        older + newer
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

    /**
     * Opens on the newest page only. The rows are seeded rather than fetched because the
     * first load waits for [pw.komet.app.backend.Api] to authorize, which never happens here.
     */
    private suspend fun startedController(): ChatController {
        seedChat()
        database.messages().upsert(
            (SERVER_TOTAL - 49..SERVER_TOTAL).mapNotNull {
                ChatEntityMapper.toMessageEntity(payload(it), ACCOUNT, CHAT)
            },
        )
        val controller = controller()
        controller.start()
        await { controller.messages.takeIf { it.size == 50 } }
        return controller
    }

    @Test
    fun aJumpFetchesAWindowInsteadOfEveryPageDownToTheMessage() = runTest {
        val controller = startedController()

        assertTrue(controller.jump("m10", time = 10L, from = null))

        await { controller.messages.firstOrNull { it.id == "m10" } }
        assertTrue("a window, not the whole history", database.messages().count(ACCOUNT, CHAT) < 150)
    }

    @Test
    fun whatTheWindowDidNotReachIsRecordedAsAHole() = runTest {
        val controller = startedController()
        val oldestBefore = database.messages().oldestTime(ACCOUNT, CHAT)!!

        controller.jump("m10", time = 10L, from = null)

        val gap = controller.gaps.single()
        assertEquals(30L, gap.edgeTime)
        assertEquals(oldestBefore, gap.tailTime)
    }

    /** A jump that lands inside a hole splits it, so both halves keep their separators. */
    @Test
    fun aJumpIntoAHoleSplitsItAroundTheSlice() = runTest {
        val controller = startedController()
        controller.jump("m10", time = 10L, from = null)
        val hole = controller.gaps.single()

        controller.jump("m150", time = 150L, from = null)

        assertEquals(
            listOf(HistoryGap(hole.edgeTime, 110L), HistoryGap(170L, hole.tailTime)),
            controller.gaps,
        )
    }

    @Test
    fun aWindowThatMeetsTheLoadedHistoryLeavesNoHole() = runTest {
        val controller = startedController()
        val oldestBefore = database.messages().oldestTime(ACCOUNT, CHAT)!!.toInt()

        controller.jump("m${oldestBefore - 5}", time = oldestBefore - 5L, from = null)

        assertTrue(controller.gaps.isEmpty())
    }

    @Test
    fun reachingTheHoleFillsItAndFinallyClosesIt() = runTest {
        val controller = startedController()
        controller.jump("m10", time = 10L, from = null)
        val gap = controller.gaps.single()

        await {
            controller.gaps.firstOrNull()?.let(controller::fillGap)
            controller.gaps.takeIf { it.isEmpty() }
        }

        val stored = database.messages().latest(ACCOUNT, CHAT, SERVER_TOTAL).map { it.time }
        assertTrue(
            "everything the hole covered is stored",
            (gap.edgeTime + 1 until gap.tailTime).all { it in stored },
        )
    }

    @Test
    fun aHoleOutlivesTheScreenThatFoundIt() = runTest {
        val controller = startedController()
        controller.jump("m10", time = 10L, from = null)
        val found = controller.gaps.single()

        val reopened = controller()
        reopened.start()

        assertEquals(found, await { reopened.gaps.firstOrNull() })
    }

    @Test
    fun aHoleTheServerHasNothingLeftForIsClosedRatherThanRetriedForever() = runTest {
        val controller = startedController()
        controller.jump("m10", time = 10L, from = null)
        val silent = controller { _, _, _, _ -> emptyList() }
        silent.start()
        val gap = await { silent.gaps.firstOrNull() }

        silent.fillGap(gap)

        assertTrue(await { silent.gaps.takeIf { it.isEmpty() } }.isEmpty())
    }

    @Test
    fun theHoleIsNotRefetchedOnceTheHistoryIsWhole() = runTest {
        val controller = startedController()
        controller.jump("m10", time = 10L, from = null)
        await {
            controller.gaps.firstOrNull()?.let(controller::fillGap)
            controller.gaps.takeIf { it.isEmpty() }
        }

        val reopened = controller()
        reopened.start()

        assertTrue(await { reopened.messages.takeIf { it.isNotEmpty() } }.isNotEmpty())
        assertEquals(emptyList<HistoryGap>(), reopened.gaps)
    }

    /** The reader meets the hole from the newer side, so that is the side it shrinks from. */
    @Test
    fun onePageFillsTheNewestPartOfTheHole() = runTest {
        val controller = startedController()
        controller.jump("m10", time = 10L, from = null)
        val gap = controller.gaps.single()

        controller.fillGap(gap)

        val moved = await { controller.gaps.singleOrNull()?.takeIf { it.tailTime < gap.tailTime } }
        assertEquals(gap.edgeTime, moved.edgeTime)
        assertEquals(gap.tailTime - 60, moved.tailTime)
        assertTrue("the page next to the tail", database.messages().byId(ACCOUNT, "m250") != null)
        assertTrue("not the page next to the edge", database.messages().byId(ACCOUNT, "m100") == null)
    }
}
