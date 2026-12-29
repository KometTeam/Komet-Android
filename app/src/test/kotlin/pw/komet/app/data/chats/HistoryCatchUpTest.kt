package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.core.database.HistoryPosition

class HistoryCatchUpTest {
    @Test
    fun targetsUseServerMessageTimeIncludingSavedMessagesButNotHiddenOrEmptyChats() {
        fun chat(id: Long) = ChatPayload(
            id = JsonPrimitive(id),
            lastEventTime = JsonPrimitive(900L),
            lastMessage = ContentMessagePayload(id = JsonPrimitive(17L), time = JsonPrimitive(30L)),
        )
        val first = HistoryHead.from(
            listOf(chat(0), chat(1).copy(status = "HIDDEN"), chat(2).copy(lastMessage = null), chat(3).copy(status = "LEFT")),
        )
        assertEquals(mapOf(0L to HistoryHead(30, "17")), first)
        val merged = HistoryHead.append(first, (10L..1_000L).map(::chat))
        assertEquals(500, merged.size)
        assertEquals(HistoryHead(30, "17"), merged[0L])
    }

    @Test
    fun skipsUncachedAndCurrentHistoryButChecksADifferentIdAtTheSameTime() {
        fun plan(time: Long?, id: String?) = HistoryCursor.plan(
            HistoryPosition(0, time, id, null), HistoryHead(80, "123"),
        )
        assertNull(plan(null, null))
        assertNull(plan(0, "90"))
        assertNull(plan(90, "124"))
        assertNull(plan(80, "123"))
        assertEquals(HistoryCursor(80, 80), plan(80, "122"))
        assertEquals(HistoryCursor(50, 80), plan(50, "100"))
    }

    @Test
    fun aPartialWindowDoesNotMoveItsCeilingWhenANewerPushArrives() {
        val original = HistoryCursor(10, 100)
        val cursor = original.after(HistoryPage(emptyList(), 40, "page_limit"))!!
        assertEquals(HistoryCursor(40, 100), cursor)
        val position = HistoryPosition(1, 150, "500", cursor.encode())
        assertEquals(cursor, HistoryCursor.plan(position, HistoryHead(150, "500")))
        assertNull(cursor.after(HistoryPage(emptyList(), 40, "complete")))
        assertEquals(cursor, cursor.after(HistoryPage(emptyList(), 40, "timestamp_boundary")))
        assertThrows(IllegalArgumentException::class.java) { cursor.after(HistoryPage(emptyList(), 101, "page_limit")) }
        assertThrows(IllegalStateException::class.java) { cursor.after(HistoryPage(emptyList(), 50, "unknown")) }
    }

    @Test
    fun aForwardPageOnlyRemovesCoveredPartsOfGaps() {
        val gaps = listOf(HistoryGap(1, 10), HistoryGap(20, 90), HistoryGap(100, 120))
        assertEquals(
            listOf(HistoryGap(1, 10), HistoryGap(20, 30), HistoryGap(60, 90), HistoryGap(100, 120)),
            HistoryGap.cover(gaps, 30, 60),
        )
        assertEquals(listOf(HistoryGap(1, 10), HistoryGap(60, 90), HistoryGap(100, 120)), HistoryGap.cover(gaps, 20, 60))
        assertEquals(listOf(HistoryGap(1, 10), HistoryGap(110, 120)), HistoryGap.cover(gaps, 20, 110))
        assertEquals(gaps, HistoryGap.cover(gaps, 10, 20))
    }
}
