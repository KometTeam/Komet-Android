package pw.komet.app.frontend.chats.search

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalMessageSearchTest {
    private fun hit(chat: Long, id: String, text: String = "example") =
        MessageSearchHit(chat, id, text, 1L, emptyList())

    @Test
    fun everyPageKeepsTheOriginalQueryAndCursorAndDeduplicatesAcrossAndWithinPages() = runTest {
        val query = " ПрИвЕт  мир 🌍 "
        val token = " 0/続+==\n"
        val calls = mutableListOf<Pair<String, String?>>()
        val first = hit(0, "42")
        val otherChat = hit(-7, "42")
        val next = hit(0, "43")
        val search = GlobalMessageSearch(query) { text, cursor ->
            calls.add(text to cursor)
            if (cursor == null) GlobalMessagePage(listOf(first, first, otherChat), token)
            else GlobalMessagePage(listOf(first.copy(text = "duplicate"), next, next), null)
        }

        search.load()
        assertEquals(listOf(first, otherChat), search.results.hits)
        assertTrue(search.results.hasMore)
        assertTrue(search.results.autoLoad)
        search.load()
        search.load()
        assertEquals(listOf(query to null, query to token), calls)
        assertEquals(listOf(first, otherChat, next), search.results.hits)
        assertFalse(search.results.hasMore)
    }

    @Test
    fun encryptedChatsAndCiphertextAreOmittedWithoutLosingTheContinuation() = runTest {
        val hidden = hit(-2, "10")
        val ciphertext = hit(-3, "11", "ciphertext")
        val visible = hit(-3, "12")
        val search = GlobalMessageSearch("example") { _, cursor ->
            val page = if (cursor == null) GlobalMessagePage(listOf(hidden, ciphertext), "c")
            else GlobalMessagePage(listOf(visible), "c")
            page.visible(setOf(-2L)) { it == "ciphertext" }
        }
        search.load()
        assertTrue(search.results.hits.isEmpty())
        assertTrue(search.results.hasMore)
        assertTrue(search.results.autoLoad)
        search.load()
        assertEquals(listOf(visible), search.results.hits)
        assertFalse(search.results.hasMore)
    }

    @Test
    fun duplicateOnlyPagesStillAdvanceTheFooterUntilTheCursorIsNull() = runTest {
        val first = hit(2, "1")
        val second = hit(2, "2")
        val search = GlobalMessageSearch("q") { _, cursor ->
            when (cursor) {
                null -> GlobalMessagePage(listOf(first), "a")
                "a" -> GlobalMessagePage(listOf(first), "b")
                "b" -> GlobalMessagePage(listOf(second), null)
                else -> error("unexpected cursor")
            }
        }
        search.load()
        search.load()
        assertEquals(2, search.results.pages)
        assertTrue(search.results.autoLoad)
        assertEquals(listOf(first), search.results.hits)
        search.load()
        assertEquals(listOf(first, second), search.results.hits)
        assertFalse(search.results.hasMore)
    }

    @Test
    fun failureKeepsThePreviousHitsAndRetriesOnlyTheFailedPage() = runTest {
        var attempts = 0
        val search = GlobalMessageSearch("q") { _, cursor ->
            if (cursor == null) GlobalMessagePage(listOf(hit(7, "1")), "next")
            else {
                check(cursor == "next")
                if (++attempts == 1) error("offline")
                GlobalMessagePage(listOf(hit(7, "2")), null)
            }
        }
        search.load()
        search.load()
        assertTrue(search.results.failed)
        assertFalse(search.results.autoLoad)
        assertEquals(listOf(hit(7, "1")), search.results.hits)
        search.load()
        assertFalse(search.results.failed)
        assertEquals(listOf(hit(7, "1"), hit(7, "2")), search.results.hits)
        assertEquals(2, attempts)
    }

    @Test
    fun oneFlightPerQueryAndCancellationDiscardsEvenALatePage() = runTest {
        val response = CompletableDeferred<GlobalMessagePage>()
        var calls = 0
        val old = GlobalMessageSearch("old") { _, cursor ->
            calls++
            if (cursor == null) GlobalMessagePage(listOf(hit(1, "1")), "more")
            else withContext(NonCancellable) { response.await() }
        }
        old.load()
        val request = launch(start = CoroutineStart.UNDISPATCHED) { old.load() }
        assertTrue(old.results.loading)
        old.load()
        assertEquals(2, calls)
        request.cancel()
        val current = GlobalMessageSearch("new") { _, _ -> GlobalMessagePage(listOf(hit(2, "3")), null) }
        current.load()
        response.complete(GlobalMessagePage(listOf(hit(1, "2")), null))
        request.join()
        assertTrue(request.isCancelled)
        assertFalse(old.results.loading)
        assertFalse(old.results.failed)
        assertEquals(listOf(hit(1, "1")), old.results.hits)
        assertEquals(listOf(hit(2, "3")), current.results.hits)
    }

    @Test
    fun snippetsRevealTheServerMatchAndFallBackToQueryWords() {
        val snippet = highlightedSnippet("before ".repeat(10) + "BaNaNa", listOf("banana"), "fruit", Color.Red)
        assertTrue(snippet.text.startsWith("…"))
        val span = snippet.spanStyles.single()
        assertEquals("BaNaNa", snippet.text.substring(span.start, span.end))
        val fallback = highlightedSnippet("İstanbul and Мир", emptyList(), "İstanbul мир", Color.Red)
        assertEquals(listOf("İstanbul", "Мир"), fallback.spanStyles.map { fallback.text.substring(it.start, it.end) })
    }
}
