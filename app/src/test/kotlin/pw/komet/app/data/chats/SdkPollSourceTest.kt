package pw.komet.app.data.chats

import kolibri.sdk.PollAnswersItem
import kolibri.sdk.PollState
import kolibri.sdk.PollStateResultsItem
import kolibri.sdk.PollVoters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kolibri.sdk.Poll as SdkPoll
import kolibri.sdk.PollVoter as SdkPollVoter

class SdkPollSourceTest {
    @Test
    fun theSdksPollReadsAsTheServersOne() {
        val poll = SdkPoll(
            pollId = "42",
            title = "Lunch?",
            answers = listOf(PollAnswersItem(1, "Yes"), PollAnswersItem(2, "No")),
            anonymous = true,
            multiple = true,
            allowRevote = false,
            closed = false,
            subscribersOnly = false,
            state = PollState(total = 3, results = listOf(PollStateResultsItem(1, 2, true), PollStateResultsItem(2, 1, false))),
        )

        val parsed = PollParser.parse(SdkPollSource.wire(poll))

        assertEquals(42L, parsed.pollId)
        assertTrue(parsed.isMultiple)
        assertTrue(parsed.isAnonymous)
        assertNull(parsed.voterQuery(4L, "35", 1L))
        assertEquals(3, parsed.total)
        assertEquals(listOf(2, 1), parsed.answers.map { it.voteCount })
        assertEquals(listOf(true, false), parsed.answers.map { it.mine })
        assertTrue(parsed.votedBy(7L))
    }

    @Test
    fun voterIdsTimesAndMarkersKeepTheirFullPrecision() {
        val page = PollVoters(
            voteCount = 3,
            nextMarker = "9007199254740993",
            voters = listOf(
                SdkPollVoter("9007199254740995", "1799000000123"),
                SdkPollVoter("0", "0"),
                SdkPollVoter("bad", "1"),
                SdkPollVoter("8", "bad"),
            ),
        )
        val result = SdkPollSource.voterPage(page)
        assertEquals(3L, result.voteCount)
        assertEquals(listOf(PollVoter(9007199254740995L, 1799000000123L), PollVoter(8L, null)), result.voters)
        assertEquals(9007199254740993L, result.nextMarker)
        for (marker in listOf(null, "0", "-1", "invalid")) {
            assertNull(SdkPollSource.voterPage(page.copy(nextMarker = marker)).nextMarker)
        }
    }
}
