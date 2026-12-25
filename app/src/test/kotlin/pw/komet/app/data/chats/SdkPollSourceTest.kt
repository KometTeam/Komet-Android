package pw.komet.app.data.chats

import kolibri.sdk.PollAnswersItem
import kolibri.sdk.PollState
import kolibri.sdk.PollStateResultsItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kolibri.sdk.Poll as SdkPoll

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
        assertEquals(3, parsed.total)
        assertEquals(listOf(2, 1), parsed.answers.map { it.voteCount })
        assertEquals(listOf(true, false), parsed.answers.map { it.mine })
        assertTrue(parsed.votedBy(7L))
    }
}
