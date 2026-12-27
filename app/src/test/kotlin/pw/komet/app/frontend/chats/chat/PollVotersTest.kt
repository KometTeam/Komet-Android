package pw.komet.app.frontend.chats.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.chats.Poll
import pw.komet.app.data.chats.PollAnswer
import pw.komet.app.data.chats.PollVoter
import pw.komet.app.data.chats.PollVoterPage
import pw.komet.app.data.chats.PollVoterQuery

class PollVotersTest {
    @Test
    fun queriesUseTheAnswerIdNotItsPositionAndNeverTruncateIt() {
        val poll = Poll(-8, "Q", Poll.MULTIPLE, answers = listOf(PollAnswer(105, "A", mine = true)))
        assertEquals(PollVoterQuery(-42, 9007199254740993L, -8, 105), poll.voterQuery(-42, "9007199254740993", 105))
        assertNull(poll.voterQuery(-42, "temp_1", 105))
        assertNull(poll.voterQuery(-42, "1", 0))
        assertNull(poll.voterQuery(-42, "1", 4294967401L))
        assertNull(poll.copy(settings = Poll.ANONYMOUS).voterQuery(-42, "1", 105))
    }

    @Test
    fun failuresRetryTheSameMarkerAndRepeatedVotersAndMarkerCyclesAreIgnored() = runTest {
        val markers = mutableListOf<Long>()
        val a = PollVoter(11, 12)
        val b = PollVoter(21, 22)
        val state = PollVotersState { marker ->
            markers += marker
            when (markers.size) {
                1 -> PollVoterPage(2, listOf(a, a), 9007199254740993L)
                2 -> error("offline")
                3 -> PollVoterPage(2, listOf(a, b), 3)
                else -> PollVoterPage(2, emptyList(), 9007199254740993L)
            }
        }
        state.load()
        state.load()
        assertTrue(state.failed)
        assertEquals(listOf(a), state.voters)
        state.load()
        assertFalse(state.failed)
        assertEquals(listOf(a, b), state.voters)
        state.load()
        state.load()
        assertNull(state.nextMarker)
        assertEquals(listOf(0L, 9007199254740993L, 9007199254740993L, 3L), markers)
    }

    @Test
    fun onlyOneRequestRunsAtATimeAndAnEmptyFinalPageEndsTheList() = runTest {
        val result = CompletableDeferred<PollVoterPage>()
        var calls = 0
        val state = PollVotersState { calls++; result.await() }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { state.load() }
        assertTrue(state.loading)
        state.load()
        result.complete(PollVoterPage(0, emptyList(), null))
        first.join()
        state.load()
        assertFalse(state.loading)
        assertNull(state.nextMarker)
        assertEquals(1, calls)
    }
}
