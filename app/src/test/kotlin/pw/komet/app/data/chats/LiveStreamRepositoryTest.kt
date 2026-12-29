package pw.komet.app.data.chats

import kolibri.sdk.Chat
import kolibri.sdk.ChatListSnapshot
import kolibri.sdk.ChatListSnapshotItemsItem
import kolibri.sdk.ChatPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.sdk.SdkSignal

@OptIn(ExperimentalCoroutinesApi::class)
class LiveStreamRepositoryTest {
    private val authorized = MutableStateFlow(false)
    private val lookups = mutableListOf<Long>()
    private var snapshots = 0

    private fun page(vararg rows: Pair<Long, String?>) = ChatPage(
        items = rows.map { (id, time) -> Chat(id.toString(), liveStreamUpdateTime = time) },
        completion = "complete",
    )

    private fun snapshot(vararg rows: Pair<Long, String?>, generation: String = "1") = ChatListSnapshot(
        generation, "1",
        rows.map { (id, time) -> ChatListSnapshotItemsItem(id.toString(), liveStreamUpdateTime = time) },
    )

    private fun TestScope.repository(
        current: suspend () -> ChatListSnapshot = { snapshot() },
        fetch: suspend (Long) -> Chat = { Chat(it.toString()) },
    ): LiveStreamRepository {
        val streams = LiveStreamRepository(
            currentList = { snapshots++; current() },
            fetch = { lookups.add(it); fetch(it) },
        )
        backgroundScope.launch { streams.follow(authorized) }
        return streams
    }

    private fun TestScope.watch(streams: LiveStreamRepository, id: Long, values: MutableList<Boolean> = mutableListOf()) =
        backgroundScope.launch { streams.isLive(id).toList(values) }

    @Test
    fun loginPagesAndCurrentListSeedBadgesWithoutPollingOrExpiry() = runTest {
        val streams = repository(current = { snapshot(-1L to "0", -2L to "4", -3L to null) })
        streams.applyLogin("1", page(-1L to "1", -2L to "0", -3L to "9007199254740993"))
        assertTrue(streams.isLive(-1).first())
        assertFalse(streams.isLive(-2).first())
        streams.applyPage(page(-4L to "8", -5L to "0"))
        val values = List(5) { mutableListOf<Boolean>() }
        values.forEachIndexed { index, states -> watch(streams, -(index + 1L), states) }
        advanceTimeBy(1_000)
        assertEquals(0, snapshots)
        authorized.value = true
        advanceTimeBy(3_600_000)
        assertEquals(listOf(false, true, true, true, false), values.map { it.last() })
        assertEquals(1, snapshots)
        assertTrue(lookups.isEmpty())
    }

    @Test
    fun eventChangesBothViewersImmediatelyAndWinsOverLatePages() = runTest {
        val streams = repository()
        streams.applyLogin("1", page())
        authorized.value = true
        val row = mutableListOf<Boolean>()
        val header = mutableListOf<Boolean>()
        watch(streams, -10, row)
        watch(streams, -10, header)
        runCurrent()
        streams.onSignal(SdkSignal.LiveStreamChanged("1", -10, 12))
        runCurrent()
        streams.onSignal(SdkSignal.LiveStreamChanged("1", -10, 12))
        streams.applyPage(page(-10L to null))
        streams.onSignal(SdkSignal.LiveStreamChanged("2", -10, 0))
        advanceTimeBy(600_000)
        assertEquals(listOf(false, true), row)
        streams.onSignal(SdkSignal.LiveStreamChanged("1", -10, 0))
        streams.applyPage(page(-10L to "12"))
        runCurrent()
        assertEquals(listOf(false, true, false), row)
        assertEquals(row, header)
        assertTrue(lookups.isEmpty())
    }

    @Test
    fun missingMarkersGetOneCardPerVisibleChannelEvenOnErrorsAndReopening() = runTest {
        val streams = repository(current = { throw ApiException(ApiError.NotConnected) }) { id ->
            when (id) {
                -1L -> throw ApiException(ApiError.Timeout)
                -2L -> Chat("-99", liveStreamUpdateTime = "1")
                -3L -> Chat("-3")
                else -> Chat(id.toString(), liveStreamUpdateTime = "10")
            }
        }
        streams.applyLogin("1", page(-1L to "-1", -2L to "bad", -3L to null))
        val values = List(4) { mutableListOf<Boolean>() }
        values.forEachIndexed { index, states -> watch(streams, -(index + 1L), states) }
        watch(streams, 0)
        val header = watch(streams, -1)
        val transient = watch(streams, -5)
        authorized.value = true
        advanceTimeBy(250)
        transient.cancel()
        advanceTimeBy(1_000)
        header.cancel()
        watch(streams, -1)
        advanceTimeBy(3_600_000)
        assertEquals(listOf(false, false, false, true), values.map { it.last() })
        assertEquals(listOf(-1L, -2L, -3L, -4L), lookups)
        assertFalse(streams.isLive(-99).first())
    }

    @Test
    fun lossRechecksCurrentListAndMissingVisibleCardsWithoutReplayingLogin() = runTest {
        val streams = repository(current = {
            if (snapshots == 1) snapshot() else snapshot(-1L to "0", -2L to null)
        }) { id -> Chat(id.toString(), liveStreamUpdateTime = if (id == -2L) "0" else null) }
        streams.applyLogin("1", page(-1L to "10", -2L to "10", -3L to "10"))
        val values = List(3) { mutableListOf<Boolean>() }
        values.forEachIndexed { index, states -> watch(streams, -(index + 1L), states) }
        authorized.value = true
        advanceTimeBy(1_000)
        assertTrue(lookups.isEmpty())
        streams.onSignal(SdkSignal.Lost)
        advanceTimeBy(1_000)
        assertEquals(2, snapshots)
        assertEquals(listOf(-2L, -3L), lookups)
        assertEquals(listOf(false, false, true), values.map { it.last() })
    }

    @Test
    fun aStopDuringSnapshotOrCardReadCannotBeUndoneByTheAnswer() = runTest {
        val current = CompletableDeferred<ChatListSnapshot>()
        val card = CompletableDeferred<Chat>()
        val streams = repository(current = { current.await() }) { card.await() }
        streams.applyLogin("1", page())
        authorized.value = true
        watch(streams, -1)
        watch(streams, -2)
        runCurrent()
        assertEquals(1, snapshots)
        streams.onSignal(SdkSignal.LiveStreamChanged("1", -1, 0))
        current.complete(snapshot(-1L to "1"))
        advanceTimeBy(1_000)
        assertEquals(listOf(-2L), lookups)
        streams.onSignal(SdkSignal.LiveStreamChanged("1", -2, 0))
        card.complete(Chat("-2", liveStreamUpdateTime = "7"))
        runCurrent()
        assertFalse(streams.isLive(-1).first())
        assertFalse(streams.isLive(-2).first())
    }

    @Test
    fun reconnectCancelsTheOldLookupAndRejectsLateEventsFromThatGeneration() = runTest {
        var cancelled = false
        val streams = repository(current = { snapshot(generation = snapshots.toString()) }) {
            if (lookups.size == 1) {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
            Chat(it.toString(), liveStreamUpdateTime = "2")
        }
        streams.applyLogin("1", page())
        val values = mutableListOf<Boolean>()
        watch(streams, -1, values)
        authorized.value = true
        advanceTimeBy(1_000)
        authorized.value = false
        runCurrent()
        assertTrue(cancelled)
        streams.applyLogin("2", page())
        authorized.value = true
        advanceTimeBy(1_000)
        streams.onSignal(SdkSignal.LiveStreamChanged("1", -1, 0))
        runCurrent()
        assertEquals(listOf(false, true), values)
        assertEquals(2, snapshots)
        assertEquals(listOf(-1L, -1L), lookups)
    }
}
