package pw.komet.app.data.calls

import kolibri.sdk.CallHistoryItem
import pw.komet.app.backend.protocol.CallMessagePayload
import java.util.Calendar

/** VIDEO_CHAT_HISTORY (79) rows: a message with a CALL attachment. Port of CallsModule. */
object CallHistoryParser {
    fun parse(messages: List<CallMessagePayload>, myId: Long): List<CallEntry> =
        group(messages.mapNotNull { raw(it, myId) })

    /**
     * The SDK's rows name no participants, so whom an outgoing call reached is read off the
     * dialog's id (peer xor me); a group call's chat id is negative and names nobody. Not yet
     * checked against a live answer.
     */
    fun parseHistory(items: List<CallHistoryItem>, myId: Long): List<CallEntry> =
        group(items.map { raw(it, myId) }.sortedByDescending { it.time }.distinctBy { it.id })

    private fun raw(item: CallHistoryItem, myId: Long): RawCall {
        val caller = item.callerId.toLongOrNull() ?: 0L
        val chat = item.chatId.toLongOrNull() ?: 0L
        val outgoing = caller == myId
        val peer = if (!outgoing) caller else if (chat > 0L) chat xor myId else 0L
        val duration = item.durationMs?.toLongOrNull() ?: 0L
        return RawCall(
            id = item.historyId,
            peerId = peer,
            status = status(outgoing, item.hangupType.orEmpty(), duration),
            time = item.time.toLongOrNull() ?: 0L,
            hasJoinLink = item.joinLink != null,
        )
    }

    private class RawCall(
        val id: String,
        val peerId: Long,
        val status: CallStatus,
        val time: Long,
        val hasJoinLink: Boolean,
    )

    private fun raw(message: CallMessagePayload, myId: Long): RawCall? {
        val attach = message.attaches.firstOrNull { it.type?.uppercase() == "CALL" } ?: return null
        val id = message.resolvedId?.takeIf(String::isNotEmpty) ?: return null
        val sender = message.resolvedSender
        val outgoing = sender == myId
        val peerId = if (outgoing) attach.contactIds.firstOrNull() ?: 0L else sender
        return RawCall(
            id = id,
            peerId = peerId,
            status = status(outgoing, attach.hangupType.orEmpty(), attach.duration.toLong()),
            time = message.resolvedTime,
            hasJoinLink = attach.hasJoinLink,
        )
    }

    private fun status(outgoing: Boolean, hangup: String, duration: Long): CallStatus = when {
        outgoing -> if (hangup == "CANCELED" || duration == 0L) CallStatus.Canceled else CallStatus.Outgoing
        hangup in FAILED_HANGUPS || duration == 0L -> CallStatus.Missed
        else -> CallStatus.Incoming
    }

    private fun group(raw: List<RawCall>): List<CallEntry> {
        val out = ArrayList<CallEntry>()
        var index = 0
        while (index < raw.size) {
            val head = raw[index]
            var next = index + 1
            while (next < raw.size &&
                raw[next].peerId == head.peerId &&
                raw[next].status == head.status &&
                sameDay(raw[next].time, head.time)
            ) {
                next++
            }
            out.add(
                CallEntry(
                    historyIds = raw.subList(index, next).map { it.id },
                    peerId = head.peerId,
                    status = head.status,
                    timeMillis = head.time,
                    isGroup = head.hasJoinLink,
                ),
            )
            index = next
        }
        return out
    }

    private fun sameDay(a: Long, b: Long): Boolean {
        val first = Calendar.getInstance().apply { timeInMillis = a }
        val second = Calendar.getInstance().apply { timeInMillis = b }
        return first.get(Calendar.YEAR) == second.get(Calendar.YEAR) &&
            first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR)
    }

    private val FAILED_HANGUPS = setOf("CANCELED", "REJECTED", "MISSED")
}
