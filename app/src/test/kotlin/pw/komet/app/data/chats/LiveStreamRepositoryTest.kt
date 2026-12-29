package pw.komet.app.data.chats

import kolibri.sdk.Attachment
import kolibri.sdk.LiveStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveStreamRepositoryTest {
    private val authorized = MutableStateFlow(true)

    private fun TestScope.repository(fetch: suspend (LongArray) -> List<LiveStream>): LiveStreamRepository {
        val streams = LiveStreamRepository({ testScheduler.currentTime }, fetch)
        backgroundScope.launch { streams.follow(authorized) }
        return streams
    }

    private fun TestScope.watch(streams: LiveStreamRepository, id: Long, values: MutableList<Boolean> = mutableListOf()) =
        backgroundScope.launch { streams.isLive(id).toList(values) }

    private fun stream(id: Long, time: Long, live: Boolean) = LiveStream(
        chatId = id.toString(),
        updateTime = time.toString(),
        media = Attachment(video = JsonObject(mapOf("live" to JsonPrimitive(live)))),
    )

    @Test
    fun batchesVisibleChannelsAndThrottlesEachAcrossListAndHeader() = runTest {
        authorized.value = false
        val calls = mutableListOf<List<Long>>()
        val streams = repository { ids -> calls.add(ids.toList()); emptyList() }
        watch(streams, 0)
        val row = watch(streams, -10)
        val header = watch(streams, -10)
        val second = watch(streams, -20)
        advanceTimeBy(2_000)
        assertTrue(calls.isEmpty())
        authorized.value = true
        advanceTimeBy(250)
        watch(streams, -30).cancel()
        advanceTimeBy(300)
        assertEquals(listOf(listOf(-10L, -20L)), calls)

        row.cancel()
        second.cancel()
        val newRow = watch(streams, -40)
        advanceTimeBy(1_000)
        assertEquals(listOf(-40L), calls.last())
        newRow.cancel()
        advanceTimeBy(60_000)
        assertEquals(3, calls.size)
        assertEquals(listOf(-10L), calls.last())
        header.cancel()
        advanceTimeBy(180_000)
        assertEquals(3, calls.size)
    }

    @Test
    fun requiresAnExplicitBooleanLiveVideoForTheRequestedChannel() = runTest {
        val streams = repository {
            listOf(
                stream(-1, 1, false),
                stream(-4, 1, true),
                LiveStream("-2", "1", Attachment(photo = JsonObject(emptyMap()))),
                LiveStream("-3", "1", Attachment(video = JsonObject(mapOf("live" to JsonPrimitive("true"))))),
                stream(-9, 1, true),
            )
        }
        val values = List(4) { mutableListOf<Boolean>() }
        values.forEachIndexed { index, states -> watch(streams, -(index + 1L), states) }
        advanceTimeBy(1_000)
        assertEquals(listOf(false, false, false, true), values.map { it.last() })
    }

    @Test
    fun staleUpdatesAndOmissionsDoNotEndALiveStreamButANewerFalseDoes() = runTest {
        var call = 0
        val time = 9_007_199_254_740_993L
        val streams = repository {
            when (++call) {
                1 -> listOf(stream(-1, time, true))
                2 -> emptyList()
                3 -> listOf(stream(-1, time - 1, false))
                else -> listOf(stream(-1, time + 1, false))
            }
        }
        val values = mutableListOf<Boolean>()
        watch(streams, -1, values)
        advanceTimeBy(123_000)
        assertEquals(listOf(false, true), values)
        authorized.value = false
        runCurrent()
        authorized.value = true
        advanceTimeBy(1_000)
        assertEquals(4, call)
        assertEquals(listOf(false, true, false), values)
    }

    @Test
    fun unconfirmedLiveBadgeExpiresAndPollingSurvivesFailure() = runTest {
        var call = 0
        val streams = repository {
            when (++call) {
                2 -> error("temporarily unavailable")
                3 -> emptyList()
                else -> listOf(stream(-1, 1, true))
            }
        }
        val values = mutableListOf<Boolean>()
        watch(streams, -1, values)
        advanceTimeBy(180_501)
        assertEquals(listOf(false, true, false), values)
        advanceTimeBy(2_000)
        assertEquals(listOf(false, true, false, true), values)
    }

    @Test
    fun disconnectCancelsAnInFlightRequestAndReconnectChecksAgain() = runTest {
        var calls = 0
        val streams = repository {
            if (++calls == 1) awaitCancellation()
            listOf(stream(-1, 1, true))
        }
        val values = mutableListOf<Boolean>()
        watch(streams, -1, values)
        advanceTimeBy(1_000)
        authorized.value = false
        advanceTimeBy(1_000)
        authorized.value = true
        advanceTimeBy(1_000)
        assertEquals(listOf(false, true), values)
    }
}
