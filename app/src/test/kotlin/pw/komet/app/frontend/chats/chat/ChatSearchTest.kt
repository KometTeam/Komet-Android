package pw.komet.app.frontend.chats.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.chats.MessageSearchHit
import pw.komet.app.data.chats.MessageSearchPage

class ChatSearchTest {
    /**
     * Its own scope on the test scheduler: work started from [runTest]'s backgroundScope
     * never runs, because virtual time only advances as far as foreground work needs.
     */
    private fun TestScope.chatSearch(search: suspend (String) -> List<MessageSearchHit>) =
        ChatSearch(CoroutineScope(StandardTestDispatcher(testScheduler))) { query, _ ->
            val hits = search(query)
            MessageSearchPage(hits, hits.size, null)
        }

    /** A server holding [count] hits, handed out [page] at a time behind a marker. */
    private fun TestScope.pagedSearch(count: Int, page: Int, asked: MutableList<String?> = mutableListOf()) =
        ChatSearch(CoroutineScope(StandardTestDispatcher(testScheduler))) { _, marker ->
            asked += marker
            val from = marker?.toInt() ?: 0
            val hits = (from until minOf(from + page, count)).map { hit("m$it") }
            MessageSearchPage(hits, count, (from + hits.size).takeIf { hits.isNotEmpty() }?.toString())
        }

    private fun hit(text: String) = MessageSearchHit(
        messageId = text,
        senderId = 1L,
        time = 0L,
        text = text,
        highlights = emptyList(),
    )

    @Test
    fun typingWaitsForAPauseBeforeAskingTheServer() = runTest {
        val asked = mutableListOf<String>()
        val search = chatSearch { query ->
            asked.add(query)
            listOf(hit(query))
        }

        search.onQueryChanged("h")
        advanceTimeBy(100)
        search.onQueryChanged("he")
        advanceTimeBy(100)
        search.onQueryChanged("hey")
        advanceUntilIdle()

        assertEquals(listOf("hey"), asked)
        assertEquals(listOf("hey"), search.results.map { it.text })
    }

    @Test
    fun aSlowAnswerCannotOverwriteANewerQuery() = runTest {
        val search = chatSearch { query ->
            if (query == "old") delay(10_000)
            listOf(hit(query))
        }

        search.onQueryChanged("old")
        advanceTimeBy(400)
        search.onQueryChanged("new")
        advanceUntilIdle()

        assertEquals(listOf("new"), search.results.map { it.text })
    }

    @Test
    fun submitDoesNotWaitForTheDebounce() = runTest {
        val search = chatSearch { query -> listOf(hit(query)) }

        search.onQueryChanged("now")
        search.submit()
        advanceTimeBy(10)

        assertEquals(listOf("now"), search.results.map { it.text })
    }

    @Test
    fun clearingTheFieldForgetsTheResults() = runTest {
        val search = chatSearch { query -> listOf(hit(query)) }
        search.onQueryChanged("hey")
        advanceUntilIdle()

        search.onQueryChanged("")
        advanceUntilIdle()

        assertTrue(search.results.isEmpty())
        assertFalse(search.performed)
        assertFalse(search.loading)
    }

    @Test
    fun aFailedSearchReadsAsNothingFoundRatherThanASpinner() = runTest {
        val search = chatSearch { error("no connection") }

        search.onQueryChanged("hey")
        advanceUntilIdle()

        assertTrue(search.results.isEmpty())
        assertTrue(search.performed)
        assertFalse(search.loading)
    }

    @Test
    fun closingResetsEverything() = runTest {
        val search = chatSearch { query -> listOf(hit(query)) }
        search.open()
        search.onQueryChanged("hey")
        advanceUntilIdle()

        search.close()

        assertFalse(search.active)
        assertEquals("", search.query)
        assertTrue(search.results.isEmpty())
        assertFalse(search.performed)
    }

    @Test
    fun theNewestHitIsShownAtOnceAndTheArrowsStepThroughThem() = runTest {
        val search = pagedSearch(count = 3, page = 30)
        search.onQueryChanged("q")
        advanceUntilIdle()

        assertEquals("m0", search.current?.messageId)
        assertFalse(search.canNewer)
        search.older()
        search.older()
        assertEquals("m2", search.current?.messageId)
        assertFalse(search.canOlder)
        search.newer()
        assertEquals("m1", search.current?.messageId)
        assertEquals(4, search.moves)
    }

    @Test
    fun steppingPastALoadedPageAsksForTheNextFromItsMarker() = runTest {
        val asked = mutableListOf<String?>()
        val search = pagedSearch(count = 7, page = 3, asked = asked)
        search.onQueryChanged("q")
        advanceUntilIdle()

        repeat(6) {
            search.older()
            advanceUntilIdle()
        }

        assertEquals(listOf(null, "3", "6"), asked)
        assertEquals("m6", search.current?.messageId)
        assertEquals(7, search.total)
        assertFalse(search.canOlder)
    }

    @Test
    fun aHitPickedFromTheListIsShownAndTheListCloses() = runTest {
        val search = pagedSearch(count = 3, page = 30)
        search.onQueryChanged("q")
        advanceUntilIdle()
        search.toggleList()

        search.show(search.results[2])

        assertFalse(search.showingList)
        assertEquals(2, search.index)
    }
}

