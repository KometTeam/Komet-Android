package pw.komet.app.frontend.chats.chat

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedSearchTest {
    private fun source(stored: List<SearchCandidate>): suspend (Long, Int) -> List<SearchCandidate> = { before, limit ->
        stored.filter { it.time < before }.sortedByDescending { it.time }.take(limit)
    }

    private fun message(id: Int, text: String?) = SearchCandidate("m$id", 7L, id.toLong(), text)

    @Test
    fun everyWordMustBeThereInAnyCase() {
        assertTrue(EncryptedSearch.matches("Встреча завтра в Офисе", listOf("офис", "завтра")))
        assertFalse(EncryptedSearch.matches("Встреча завтра", listOf("офис", "завтра")))
    }

    @Test
    fun hitsComeNewestFirstAndSkipWhatCannotBeRead() = runTest {
        val search = EncryptedSearch(source(listOf(message(1, "secret plan"), message(2, null), message(3, "the PLAN"))))

        val page = search.search("plan", null)

        assertEquals(listOf("m3", "m1"), page.hits.map { it.messageId })
        assertEquals(2, page.total)
        assertEquals(listOf("plan"), page.hits.first().highlights)
        assertNull(page.nextMarker)
    }

    @Test
    fun aLongHistoryIsWalkedWholeAndHandedOutInPages() = runTest {
        val stored = (1..1000).map { message(it, if (it % 10 == 0) "match $it" else "other") }
        val search = EncryptedSearch(source(stored))

        val first = search.search("match", null)
        val second = search.search("match", first.nextMarker)

        assertEquals(100, first.total)
        assertEquals(EncryptedSearch.PAGE, first.hits.size)
        assertEquals("m1000", first.hits.first().messageId)
        assertEquals(50, second.hits.size)
        assertEquals("m10", second.hits.last().messageId)
        assertNull(second.nextMarker)
    }

    @Test
    fun aBlankQueryFindsNothing() = runTest {
        assertEquals(0, EncryptedSearch(source(listOf(message(1, "x")))).search("   ", null).total)
    }
}
