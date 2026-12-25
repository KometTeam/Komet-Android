package pw.komet.app.data.chats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryGapTest {
    private val page = (151L..200L).toList()

    @Test
    fun aFullPageNewerThanEverythingStoredLeavesAHoleBehindIt() {
        assertEquals(HistoryGap(edgeTime = 100L, tailTime = 151L), HistoryGap.behindLatestPage(100L, page, 50))
    }

    @Test
    fun aPageThatReachesTheStoreJoinsUp() {
        assertNull(HistoryGap.behindLatestPage(160L, page, 50))
        assertNull(HistoryGap.behindLatestPage(151L, page, 50))
    }

    @Test
    fun aShortPageReachesTheStartOfTheChat() {
        assertNull(HistoryGap.behindLatestPage(100L, page.takeLast(20), 50))
    }

    @Test
    fun anEmptyStoreHasNothingToJoin() {
        assertNull(HistoryGap.behindLatestPage(null, page, 50))
    }
}
