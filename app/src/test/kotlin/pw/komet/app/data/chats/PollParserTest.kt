package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ProtocolJson

class PollParserTest {
    private fun json(text: String) = ProtocolJson.decodeFromString<JsonObject>(text)

    private val poll = json(
        """
        {"pollId":5,"title":"Lunch?","settings":2,
         "answers":[{"answerId":1,"text":"Yes"},{"answerId":2,"text":"No"}],
         "state":{"total":3,"result":[
           {"answerId":1,"voteCount":2,"rate":66.7,"votes":[10,{"userId":11}],"options":1},
           {"answerId":2,"voteCount":1,"votes":[12]}]}}
        """,
    )

    @Test
    fun resultsAreLaidOverTheAnswersById() {
        val parsed = PollParser.parse(poll)

        assertEquals(5L, parsed.pollId)
        assertTrue(parsed.isMultiple)
        assertEquals(3, parsed.total)
        assertEquals(PollAnswer(1, "Yes", 2, 66.7, listOf(10, 11), mine = true), parsed.answers[0])
        assertEquals(PollAnswer(2, "No", 1, 0.0, listOf(12), mine = false), parsed.answers[1])
    }

    @Test
    fun anAccountHasVotedWhenAnAnswerIsMarkedMineOrListsIt() {
        val parsed = PollParser.parse(poll)

        assertTrue(parsed.votedBy(99))
        val unmarked = parsed.copy(answers = parsed.answers.map { it.copy(mine = false) })
        assertTrue(unmarked.votedBy(12))
        assertFalse(unmarked.votedBy(99))
    }

    @Test
    fun aVoteReplacesOnlyTheResults() {
        val before = PollParser.parse(poll)
        val after = PollParser.withState(
            before,
            json("""{"total":4,"result":[{"answerId":2,"voteCount":2,"options":1}]}"""),
        )

        assertEquals("Lunch?", after.title)
        assertEquals(listOf("Yes", "No"), after.answers.map { it.text })
        assertEquals(4, after.total)
        assertEquals(0, after.answers[0].voteCount)
        assertTrue(after.answers[1].mine)
    }

    @Test
    fun aPollWithoutStateHasNoVotes() {
        val parsed = PollParser.parse(json("""{"pollId":1,"title":"T","answers":[{"answerId":1,"text":"A"}]}"""))

        assertEquals(0, parsed.total)
        assertFalse(parsed.isMultiple)
        assertFalse(parsed.votedBy(1))
    }
}
