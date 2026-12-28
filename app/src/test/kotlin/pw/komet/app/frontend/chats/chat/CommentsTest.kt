package pw.komet.app.frontend.chats.chat

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ContentMessagePayload

@OptIn(ExperimentalCoroutinesApi::class)
class CommentsTest {
    @Test
    fun visiblePostsAreDebouncedAndRequestedOnceInBatchesOfFifty() = runTest {
        val calls = mutableListOf<List<Long>>()
        val counts = CommentCounts(this) { posts ->
            calls += posts
            posts.associateWith { it.toInt() }
        }
        repeat(2) { for (id in 0L..103L) counts.want(id) }
        advanceTimeBy(299)
        assertTrue(calls.isEmpty())
        advanceUntilIdle()
        assertEquals(listOf(50, 50, 3), calls.map { it.size })
        assertEquals((1L..103L).toList(), calls.flatten())
        assertEquals(103, counts.labelCount(103))
        counts.want(1)
        counts.want(42, refresh = true)
        advanceUntilIdle()
        assertEquals(4, calls.size)
        assertEquals(listOf(42L), calls.last())
    }

    @Test
    fun failedCountsCanBeAskedAgainAndZeroOrUnknownUsesTheWriteLabel() = runTest {
        var calls = 0
        val counts = CommentCounts(this) {
            if (++calls == 1) error("offline")
            mapOf(1L to 0, 2L to 7)
        }
        assertNull(counts.labelCount(2))
        repeat(2) {
            counts.want(1)
            counts.want(2)
            counts.want(3)
            advanceUntilIdle()
        }
        assertEquals(2, calls)
        assertNull(counts.labelCount(1))
        assertEquals(7, counts.labelCount(2))
        assertNull(counts.labelCount(3))
    }

    @Test
    fun overlappingPagesAndLateHistoryDoNotDuplicateOrResurrectComments() {
        val thread = CommentTimeline(1, 123)
        thread.merge(comment(3, "new"))
        thread.merge(comment(2, "edited"))
        thread.merge(comment(2, "old"), history = emptyMap())
        thread.merge(comment(1, "first"), history = emptyMap())
        assertEquals(listOf("first", "edited", "new"), thread.snapshot().map { it.text })
        val before = thread.snapshot().associateBy { it.id }
        thread.merge(comment(3, "newer"), history = before)
        thread.merge(comment(2, "pushed"))
        thread.merge(comment(2, "stale"), history = before)
        assertEquals(listOf("first", "pushed", "newer"), thread.snapshot().map { it.text })
        thread.remove("2")
        thread.merge(comment(2, "old"), history = emptyMap())
        thread.merge(comment(1, "first").copy(status = "REMOVED"))
        assertEquals(listOf("3"), thread.snapshot().map { it.id })
        assertFalse(thread.merge(ContentMessagePayload()))
    }

    @Test
    fun aReceiptAndAnEchoReplaceOnlyOurOptimisticRowInEitherOrder() {
        val sent = comment(5, "sent").copy(sender = JsonPrimitive(1), cid = JsonPrimitive(13))
        for (echoFirst in listOf(true, false)) {
            val thread = CommentTimeline(1, 123)
            val pending = parseChatMessage(sent)!!.copy(id = "temp_13", status = "sending")
            thread.put(pending)
            thread.merge(comment(4, "peer").copy(cid = JsonPrimitive(13)))
            assertTrue(thread.snapshot().any { it.sending })
            if (echoFirst) thread.merge(sent)
            thread.merge(sent.copy(cid = null), sentCid = 13L)
            if (!echoFirst) thread.merge(sent)
            assertEquals(listOf("4", "5"), thread.snapshot().map { it.id })
            assertFalse(thread.snapshot().any { it.sending })
        }
    }

    private fun comment(id: Int, text: String) = ContentMessagePayload(
        id = JsonPrimitive(id),
        time = JsonPrimitive(id * 1000),
        sender = JsonPrimitive(2),
        text = text,
    )
}
