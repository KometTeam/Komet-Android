package pw.komet.app.data.calls

import kolibri.sdk.CallHistoryItem
import org.junit.Assert.assertEquals
import org.junit.Test

class CallHistoryRowsTest {
    @Test
    fun aGroupRetainsEveryDistinctHistoryIdInDisplayOrderAndStopsAtAnotherOutcome() {
        val entries = CallHistoryParser.parseHistory(
            listOf(
                row("11", caller = PEER, chat = PEER xor ME, time = 1_000, duration = null),
                row("13", caller = PEER, chat = PEER xor ME, time = 3_000, duration = null),
                row("12", caller = PEER, chat = PEER xor ME, time = 2_000, duration = 1_000),
                row("14", caller = PEER, chat = PEER xor ME, time = 4_000, duration = null),
                row("13", caller = PEER, chat = PEER xor ME, time = 3_000, duration = null),
            ),
            ME,
        )

        assertEquals(listOf(listOf("14", "13"), listOf("12"), listOf("11")), entries.map { it.historyIds })
        assertEquals(listOf(2, 1, 1), entries.map { it.count })
        assertEquals("14", entries.first().id)
    }

    @Test
    fun sdkRowsBecomeTheListsEntries() {
        val entries = CallHistoryParser.parseHistory(
            listOf(
                row("1", caller = PEER, chat = PEER xor ME, time = 1_000, duration = null),
                row("2", caller = ME, chat = PEER xor ME, time = 3_000, duration = 5_000),
                row("3", caller = ME, chat = -70L, time = 2_000, duration = 5_000, link = "join"),
            ),
            ME,
        )

        assertEquals(listOf("2", "3", "1"), entries.map { it.id })
        assertEquals(listOf(PEER, 0L, PEER), entries.map { it.peerId })
        assertEquals(listOf(CallStatus.Outgoing, CallStatus.Outgoing, CallStatus.Missed), entries.map { it.status })
        assertEquals(listOf(false, true, false), entries.map { it.isGroup })
    }

    private fun row(id: String, caller: Long, chat: Long, time: Long, duration: Long?, link: String? = null) =
        CallHistoryItem(
            historyId = id,
            callId = "call-$id",
            callerId = caller.toString(),
            chatId = chat.toString(),
            callType = "AUDIO",
            time = time.toString(),
            durationMs = duration?.toString(),
            joinLink = link,
        )

    private companion object {
        const val ME = 10L
        const val PEER = 20L
    }
}
