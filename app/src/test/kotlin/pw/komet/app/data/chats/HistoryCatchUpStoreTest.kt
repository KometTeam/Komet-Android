package pw.komet.app.data.chats

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class HistoryCatchUpStoreTest {
    private lateinit var db: KometDatabase
    private lateinit var gaps: HistoryGapStore
    private val account = 10L
    private val chat = 0L
    private val head = HistoryHead(150, "150")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KometDatabase::class.java)
            .allowMainThreadQueries().build()
        gaps = HistoryGapStore(account, db)
    }

    @After
    fun tearDown() = db.close()

    private fun message(id: Long, time: Long = id) =
        ContentMessagePayload(id = JsonPrimitive(id), time = JsonPrimitive(time), text = "m$id")

    private fun row(id: Long, time: Long = id) = ChatEntityMapper.toMessageEntity(message(id, time), account, chat)!!

    private suspend fun seed() {
        val payload = ChatPayload(id = JsonPrimitive(chat), lastMessage = message(150))
        db.chats().upsert(listOf(ChatEntityMapper.toEntity(payload, account, null)!!))
        db.messages().upsert(listOf(row(1), row(2, 1)))
    }

    private fun worker(source: CatchUpSource) = HistoryCatchUp(account, db, gaps, source) { null }
    private suspend fun cursor() = db.syncState().value(account, SyncKeys.historyCursor(chat))

    @Test
    fun twoPagesCommitTogetherWithTheirBoundariesAndAnotherPassResumesWithoutLosingPushes() = runTest {
        seed()
        db.messages().upsert(listOf(row(120).copy(text = "edited"), row(121).copy(deleted = true)))
        gaps.change(chat) { listOf(HistoryGap(1, 120)) }
        val requests = mutableListOf<HistoryCursor>()
        val worker = worker { id, window, seen ->
            assertEquals(chat, id)
            requests.add(window)
            when (window.from) {
                1L -> {
                    assertEquals(setOf(1L, 2L), seen.toSet())
                    HistoryPage(listOf(message(3), message(4, 3)), 3, "page_limit")
                }
                3L -> {
                    assertEquals(setOf(3L, 4L), seen.toSet())
                    HistoryPage(listOf(message(5)), 5, "page_limit")
                }
                else -> HistoryPage(listOf(message(120), message(121), message(150)), 150, "complete")
            }
        }
        worker.recover(chat, HistoryCursor(1, 150), head)
        assertEquals(listOf(HistoryCursor(1, 150), HistoryCursor(3, 150)), requests)
        assertEquals(HistoryCursor(5, 150).encode(), cursor())
        assertEquals(listOf(HistoryGap(5, 120)), gaps.gaps(chat))
        val position = db.messages().historyPositions(account, listOf(chat), SyncKeys.HISTORY_CURSOR_PREFIX).single()
        assertEquals(120L, position.newest)
        assertEquals(cursor(), position.cursor)
        worker.recover(chat, HistoryCursor.plan(position, head)!!, head)
        assertNull(cursor())
        assertEquals(emptyList<HistoryGap>(), gaps.gaps(chat))
        assertEquals("edited", db.messages().byId(account, "120")?.text)
        assertEquals(true, db.messages().byId(account, "121")?.deleted)
        assertEquals(7, db.messages().count(account, chat))
    }

    @Test
    fun clearingHistoryWhileARequestRunsDoesNotBringItBack() = runTest {
        seed()
        val worker = worker { _, _, _ ->
            gaps.clear(chat)
            HistoryPage(listOf(message(3)), 3, "page_limit")
        }
        worker.recover(chat, HistoryCursor(1, 150), head)
        assertEquals(0, db.messages().count(account, chat))
        assertNull(cursor())
    }

    @Test
    fun timestampBoundaryStopsAndKeepsTheInclusiveCursor() = runTest {
        seed()
        var calls = 0
        worker { _, _, _ ->
            calls++
            HistoryPage(listOf(message(3, 1)), 1, "timestamp_boundary")
        }.recover(chat, HistoryCursor(1, 150), head)
        assertEquals(1, calls)
        assertEquals(HistoryCursor(1, 150).encode(), cursor())
        assertEquals(setOf("1", "2", "3"), db.messages().idsAt(account, chat, 1).toSet())
    }

    @Test
    fun disconnectCancelsTheOperationAndTheNextReadyResumesAtTheLastCommit() = runTest {
        seed()
        val ready = MutableStateFlow(true)
        val heads = MutableStateFlow(mapOf(chat to head))
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val resumed = CompletableDeferred<HistoryCursor>()
        var calls = 0
        val worker = worker { _, window, _ ->
            when (++calls) {
                1 -> HistoryPage(listOf(message(3)), 3, "page_limit")
                2 -> try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
                else -> {
                    resumed.complete(window)
                    HistoryPage(listOf(message(150)), 150, "complete")
                }
            }
        }
        withContext(Dispatchers.Default) {
            val job = launch { worker.follow(ready, heads) }
            try {
                withTimeout(5_000) {
                    started.await()
                    ready.value = false
                    cancelled.await()
                    assertEquals(HistoryCursor(3, 150).encode(), cursor())
                    ready.value = true
                    assertEquals(HistoryCursor(3, 150), resumed.await())
                }
            } finally {
                job.cancelAndJoin()
            }
        }
    }
}
