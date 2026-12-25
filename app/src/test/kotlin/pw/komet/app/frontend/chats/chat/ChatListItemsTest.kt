package pw.komet.app.frontend.chats.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.chats.HistoryGap

class ChatListItemsTest {
    private fun message(id: String, time: Long) = ChatMessage(
        id = id,
        senderId = 1L,
        text = id,
        time = time,
        status = null,
        attachPreview = null,
        control = null,
        reply = null,
        forwarded = null,
    )

    private val day = 86_400_000L

    private fun shape(items: List<ChatListItem>) = items.map {
        when (it) {
            is MessageItem -> it.message.id
            is DateItem -> "date"
            is GapItem -> "gap"
            UnreadItem -> "unread"
        }
    }

    /** A queued send from yesterday follows today's history: its day must not be keyed twice. */
    @Test
    fun aQueuedMessageFromAnEarlierDayDoesNotRepeatThatDay() {
        val messages = listOf(
            message("yesterday", 10 * day + 1_000),
            message("today", 11 * day + 1_000),
            message("queued", 10 * day + 5_000),
        )

        val keys = buildItems(messages, unreadAnchorTime = 0L, gaps = emptyList()).map { it.key }

        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun theHoleIsMarkedBetweenTheTwoMessagesItSeparates() {
        val messages = listOf(
            message("old", day),
            message("edge", 2 * day),
            message("tail", 30 * day),
            message("new", 31 * day),
        )

        val items = buildItems(
            messages,
            unreadAnchorTime = 0L,
            gaps = listOf(HistoryGap(edgeTime = 2 * day, tailTime = 30 * day)),
        )

        assertEquals(
            listOf("date", "old", "date", "edge", "gap", "date", "tail", "date", "new"),
            shape(items),
        )
    }

    @Test
    fun aHoleNoMessagePairStraddlesIsNotDrawn() {
        val messages = listOf(message("a", day), message("b", 2 * day))

        val items = buildItems(
            messages,
            unreadAnchorTime = 0L,
            gaps = listOf(HistoryGap(edgeTime = 10 * day, tailTime = 20 * day)),
        )

        assertTrue(items.none { it is GapItem })
    }

    /** Filling moves the edge, so the separator has to move with it. */
    @Test
    fun aPartlyFilledHoleMovesToItsNewEdge() {
        val messages = listOf(
            message("edge", 2 * day),
            message("filled", 10 * day),
            message("tail", 30 * day),
        )

        val items = buildItems(
            messages,
            unreadAnchorTime = 0L,
            gaps = listOf(HistoryGap(edgeTime = 10 * day, tailTime = 30 * day)),
        )

        assertEquals(
            listOf("date", "edge", "date", "filled", "gap", "date", "tail"),
            shape(items),
        )
    }

    @Test
    fun theUnreadSeparatorStillLandsOnTheFirstUnreadMessage() {
        val messages = listOf(
            message("read", day),
            message("first-unread", 2 * day),
            message("also-unread", 3 * day),
        )

        val items = buildItems(messages, unreadAnchorTime = day, gaps = emptyList())

        assertEquals(
            listOf("date", "read", "date", "unread", "first-unread", "date", "also-unread"),
            shape(items),
        )
    }

    @Test
    fun everyItemKeyIsUniqueSoTheListCanKeepItsPlace() {
        val messages = (1..40).map { message("m$it", it * day) }

        val items = buildItems(
            messages,
            unreadAnchorTime = 5 * day,
            gaps = listOf(HistoryGap(edgeTime = 10 * day, tailTime = 11 * day)),
        )

        assertEquals(items.size, items.map { it.key }.toSet().size)
    }
}
