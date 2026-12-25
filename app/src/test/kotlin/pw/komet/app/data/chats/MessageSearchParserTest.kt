package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ChatMessageSearchResponse
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageSearchHitPayload

class MessageSearchParserTest {
    private fun hit(id: String?, text: String, highlights: List<String> = emptyList()) =
        MessageSearchHitPayload(
            message = ContentMessagePayload(
                id = id?.let(::JsonPrimitive),
                sender = JsonPrimitive(42L),
                time = JsonPrimitive(1_700_000_000_000L),
                text = text,
            ),
            highlights = highlights,
        )

    @Test
    fun aHitCarriesTheMessageAndTheTermsItMatched() {
        val hits = MessageSearchParser.hits(
            ChatMessageSearchResponse(listOf(hit("7", "hello world", listOf("world")))),
        )

        assertEquals(1, hits.size)
        assertEquals("7", hits.first().messageId)
        assertEquals(42L, hits.first().senderId)
        assertEquals(1_700_000_000_000L, hits.first().time)
        assertEquals(listOf("world"), hits.first().highlights)
    }

    @Test
    fun aHitWithoutAnIdIsDropped() {
        val hits = MessageSearchParser.hits(
            ChatMessageSearchResponse(
                listOf(hit(null, "no id"), MessageSearchHitPayload(), hit("9", "kept")),
            ),
        )

        assertEquals(listOf("9"), hits.map { it.messageId })
    }

    @Test
    fun blankTermsAreNotWorthHighlighting() {
        val hits = MessageSearchParser.hits(
            ChatMessageSearchResponse(listOf(hit("1", "text", listOf("  ", "ok")))),
        )

        assertEquals(listOf("ok"), hits.first().highlights)
    }

    @Test
    fun everyOccurrenceOfEveryTermIsMarked() {
        val ranges = MessageSearchParser.highlightRanges("cat and dog and cat", listOf("cat", "dog"))

        assertEquals(listOf(0..2, 8..10, 16..18), ranges)
    }

    @Test
    fun caseDoesNotMatter() {
        val ranges = MessageSearchParser.highlightRanges("Привет, ПРИВЕТ", listOf("привет"))

        assertEquals(listOf(0..5, 8..13), ranges)
    }

    @Test
    fun touchingTermsBecomeOneRange() {
        val ranges = MessageSearchParser.highlightRanges("abcd", listOf("ab", "cd"))

        assertEquals(listOf(0..3), ranges)
    }

    @Test
    fun overlappingTermsBecomeOneRange() {
        val ranges = MessageSearchParser.highlightRanges("abcde", listOf("abc", "bcd"))

        assertEquals(listOf(0..3), ranges)
    }

    /**
     * The indices address the original string, so a term whose case folding changes
     * length must not shift the ones after it.
     */
    @Test
    fun indicesStayValidForLettersThatChangeLengthWhenLowercased() {
        val text = "İstanbul ve İzmir"
        val ranges = MessageSearchParser.highlightRanges(text, listOf("İzmir"))

        assertEquals(1, ranges.size)
        assertEquals("İzmir", text.substring(ranges.first().first, ranges.first().last + 1))
    }

    @Test
    fun aTermThatIsNotThereMarksNothing() {
        assertTrue(MessageSearchParser.highlightRanges("hello", listOf("bye")).isEmpty())
        assertTrue(MessageSearchParser.highlightRanges("", listOf("hi")).isEmpty())
        assertTrue(MessageSearchParser.highlightRanges("hello", emptyList()).isEmpty())
    }
}
