package pw.komet.app.frontend.chats.chat

import pw.komet.app.data.chats.HistoryGap
import java.util.Calendar

internal sealed interface ChatListItem {
    val key: String
}

/**
 * [identity] stays the same when a sent message's pending row is replaced by the server's,
 * so the row is not recreated in the middle of its flight in.
 */
internal class MessageItem(
    val message: ChatMessage,
    val prev: ChatMessage?,
    val next: ChatMessage?,
    val dayStartMs: Long,
    val identity: String = message.id,
) : ChatListItem {
    override val key = "msg_$identity"
}

internal class DateItem(val dayStartMs: Long) : ChatListItem {
    override val key = "date_$dayStartMs"
}

internal object UnreadItem : ChatListItem {
    override val key = "unread"
}

/** Keyed on the fixed edge, so filling moves the separator instead of replacing it. */
internal class GapItem(val gap: HistoryGap) : ChatListItem {
    override val key = "gap_${gap.edgeTime}"
}

internal fun buildItems(
    messages: List<ChatMessage>,
    unreadAnchorTime: Long,
    gaps: List<HistoryGap>,
    identityOf: (ChatMessage) -> String = { it.id },
): List<ChatListItem> {
    if (messages.isEmpty()) return emptyList()
    val items = ArrayList<ChatListItem>(messages.size + 8)
    val cal = Calendar.getInstance()
    var prevDay = -1L
    val days = HashSet<Long>()
    var unreadShown = unreadAnchorTime <= 0L
    for (i in messages.indices) {
        val msg = messages[i]
        if (i > 0 && gaps.isNotEmpty()) {
            val previous = messages[i - 1]
            gaps.firstOrNull { previous.time <= it.edgeTime && msg.time >= it.tailTime }
                ?.let { items.add(GapItem(it)) }
        }
        cal.timeInMillis = msg.time
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val day = cal.timeInMillis
        if (day != prevDay) {
            if (days.add(day)) items.add(DateItem(day))
            prevDay = day
        }
        if (!unreadShown && msg.time > unreadAnchorTime) {
            items.add(UnreadItem)
            unreadShown = true
        }
        items.add(
            MessageItem(
                message = msg,
                prev = messages.getOrNull(i - 1),
                next = messages.getOrNull(i + 1),
                dayStartMs = day,
                identity = identityOf(msg),
            ),
        )
    }
    return items
}
