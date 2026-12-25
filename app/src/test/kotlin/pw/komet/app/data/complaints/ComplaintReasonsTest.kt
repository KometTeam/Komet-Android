package pw.komet.app.data.complaints

import pw.komet.app.testing.unused
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ComplainReasonsResponse

class ComplaintReasonsTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }

    @Test
    fun reasonsAreGroupedByTypeAndEmptyIdsDropped() {
        val answer = json.decodeFromString<ComplainReasonsResponse>(
            """{"complains":[{"typeId":3,"reasons":[{"reasonId":1,"reasonTitle":"Spam"},{"reasonId":0,"reasonTitle":"x"}]},{"typeId":6,"reasons":[]}]}""",
        )
        val all = ComplaintReasons.parse(answer)
        assertEquals(listOf(ComplaintReason(1, "Spam")), all[3])
        assertTrue(all[6]!!.isEmpty())
    }

    @Test
    fun anUnlistedKindFallsBackToTheFirstThatHasReasons() {
        val all = mapOf(6 to emptyList(), 3 to listOf(ComplaintReason(1, "Spam")))
        assertEquals(listOf(ComplaintReason(1, "Spam")), ComplaintReasons.pick(all, 6))
        assertEquals(listOf(ComplaintReason(1, "Spam")), ComplaintReasons.pick(all, 9))
        assertTrue(ComplaintReasons.pick(emptyMap(), 3).isEmpty())
    }

    @Test
    fun messagesAreReportedUnderTheirChatsKind() {
        assertEquals(5, ComplaintTarget.messageIn("CHANNEL").typeId)
        assertEquals(4, ComplaintTarget.messageIn("CHAT").typeId)
        assertEquals(3, ComplaintTarget.messageIn("DIALOG").typeId)
    }
}

class BlockReportTest {
    private val now = 10L * BlockReport.WINDOW_MILLIS

    @Test
    fun aConversationOlderThanADayIsBlockedWithoutAReport() = kotlinx.coroutines.runBlocking {
        val repository = ComplaintRepository(source = unused(), olderThan = { _, _ -> true }, storedOldest = { now - 1000 })
        assertEquals(false, repository.offeredAfterBlock(1L, now))
    }

    @Test
    fun aConversationOfLessThanADayOffersOne() = kotlinx.coroutines.runBlocking {
        var askedCutoff = 0L
        val repository = ComplaintRepository(source = unused(), olderThan = { _, cutoff -> askedCutoff = cutoff; false })
        assertEquals(true, repository.offeredAfterBlock(1L, now))
        assertEquals(now - BlockReport.WINDOW_MILLIS, askedCutoff)
    }

    @Test
    fun withoutTheServerTheStoredHistoryDecidesAndNothingKnownOffersNothing() {
        val cutoff = now - BlockReport.WINDOW_MILLIS
        assertEquals(true, BlockReport.offered(null, cutoff + 1, cutoff))
        assertEquals(false, BlockReport.offered(null, cutoff - 1, cutoff))
        assertEquals(false, BlockReport.offered(null, null, cutoff))
    }
}
