package pw.komet.app.data.calls

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.CallAttachmentPayload
import pw.komet.app.backend.protocol.CallMessagePayload
import java.util.Calendar

private const val MY_ID = 1000L
private const val PEER_ID = 2000L

class CallHistoryParserTest {
    private fun at(day: Int, hour: Int): Long = Calendar.getInstance().apply {
        set(2026, Calendar.MARCH, day, hour, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun call(
        id: String,
        sender: Long,
        time: Long,
        hangupType: String? = null,
        duration: Int = 30,
        contactIds: List<Long> = listOf(PEER_ID),
        joinLink: String? = null,
    ) = CallMessagePayload(
        id = JsonPrimitive(id),
        sender = JsonPrimitive(sender),
        time = JsonPrimitive(time),
        attaches = listOf(
            CallAttachmentPayload(
                type = "CALL",
                hangupType = hangupType,
                duration = duration,
                contactIds = contactIds,
                joinLink = joinLink?.let(::JsonPrimitive),
            ),
        ),
    )

    @Test
    fun outgoingCallsAreDetectedFromTheSenderAndPeerFromTheAttachment() {
        val entries = CallHistoryParser.parse(
            listOf(call("1", sender = MY_ID, time = at(10, 12))),
            MY_ID,
        )

        assertEquals(1, entries.size)
        assertEquals(CallStatus.Outgoing, entries[0].status)
        assertEquals(PEER_ID, entries[0].peerId)
    }

    @Test
    fun incomingCallsTakeThePeerFromTheSender() {
        val entries = CallHistoryParser.parse(
            listOf(call("1", sender = PEER_ID, time = at(10, 12), contactIds = emptyList())),
            MY_ID,
        )

        assertEquals(CallStatus.Incoming, entries[0].status)
        assertEquals(PEER_ID, entries[0].peerId)
    }

    @Test
    fun zeroDurationSplitsCanceledFromMissed() {
        val outgoing = CallHistoryParser.parse(
            listOf(call("1", sender = MY_ID, time = at(10, 12), duration = 0)),
            MY_ID,
        )
        val incoming = CallHistoryParser.parse(
            listOf(call("2", sender = PEER_ID, time = at(10, 12), duration = 0, contactIds = emptyList())),
            MY_ID,
        )

        assertEquals(CallStatus.Canceled, outgoing[0].status)
        assertEquals(CallStatus.Missed, incoming[0].status)
    }

    @Test
    fun rejectedIncomingCallsCountAsMissed() {
        val entries = CallHistoryParser.parse(
            listOf(
                call(
                    "1",
                    sender = PEER_ID,
                    time = at(10, 12),
                    hangupType = "REJECTED",
                    contactIds = emptyList(),
                ),
            ),
            MY_ID,
        )

        assertEquals(CallStatus.Missed, entries[0].status)
    }

    @Test
    fun consecutiveSamePeerCallsOnOneDayAreGrouped() {
        val entries = CallHistoryParser.parse(
            listOf(
                call("1", sender = MY_ID, time = at(10, 15)),
                call("2", sender = MY_ID, time = at(10, 14)),
                call("3", sender = MY_ID, time = at(10, 13)),
            ),
            MY_ID,
        )

        assertEquals(1, entries.size)
        assertEquals(3, entries[0].count)
        assertEquals("1", entries[0].id)
    }

    @Test
    fun callsOnDifferentDaysAreNotGrouped() {
        val entries = CallHistoryParser.parse(
            listOf(
                call("1", sender = MY_ID, time = at(11, 10)),
                call("2", sender = MY_ID, time = at(10, 10)),
            ),
            MY_ID,
        )

        assertEquals(2, entries.size)
        assertTrue(entries.all { it.count == 1 })
    }

    @Test
    fun differentOutcomesBreakTheGroup() {
        val entries = CallHistoryParser.parse(
            listOf(
                call("1", sender = MY_ID, time = at(10, 15)),
                call("2", sender = MY_ID, time = at(10, 14), duration = 0),
            ),
            MY_ID,
        )

        assertEquals(2, entries.size)
        assertEquals(CallStatus.Outgoing, entries[0].status)
        assertEquals(CallStatus.Canceled, entries[1].status)
    }

    @Test
    fun aJoinLinkMarksTheEntryAsAGroupCall() {
        val entries = CallHistoryParser.parse(
            listOf(
                call("1", sender = MY_ID, time = at(10, 12), joinLink = "https://example.invalid/join"),
                call("2", sender = MY_ID, time = at(9, 12)),
            ),
            MY_ID,
        )

        assertTrue(entries[0].isGroup)
        assertFalse(entries[1].isGroup)
    }

    @Test
    fun messagesWithoutACallAttachmentAreIgnored() {
        val entries = CallHistoryParser.parse(
            listOf(
                CallMessagePayload(
                    id = JsonPrimitive("1"),
                    sender = JsonPrimitive(MY_ID),
                    time = JsonPrimitive(at(10, 12)),
                    attaches = emptyList(),
                ),
            ),
            MY_ID,
        )

        assertTrue(entries.isEmpty())
    }
}
