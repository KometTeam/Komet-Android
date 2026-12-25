package pw.komet.app.ui.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageFormattingTest {
    private fun range(
        format: TextFormat,
        start: Int,
        length: Int,
        entityId: Long? = null,
        entityName: String? = null,
        url: String? = null,
    ) = FormatRange(format, start, length, entityId, entityName, url)

    private fun single(text: String, vararg ranges: FormatRange): List<TextPiece> {
        val blocks = MessageFormatting.blocks(text, ranges.toList())
        assertEquals(1, blocks.size)
        return blocks.single().pieces
    }

    @Test
    fun textWithoutRangesIsOnePlainPiece() {
        assertEquals(listOf(TextPiece("hello")), single("hello"))
    }

    @Test
    fun emptyTextHasNoBlocks() {
        assertTrue(MessageFormatting.blocks("", emptyList()).isEmpty())
    }

    @Test
    fun aRangeSplitsTheTextAroundIt() {
        assertEquals(
            listOf(
                TextPiece("a "),
                TextPiece("bold", setOf(TextFormat.Strong)),
                TextPiece(" b"),
            ),
            single("a bold b", range(TextFormat.Strong, 2, 4)),
        )
    }

    @Test
    fun overlappingRangesCombineOnTheSharedPart() {
        val pieces = single(
            "abcd",
            range(TextFormat.Strong, 0, 3),
            range(TextFormat.Emphasized, 2, 2),
        )
        assertEquals(
            listOf(
                TextPiece("ab", setOf(TextFormat.Strong)),
                TextPiece("c", setOf(TextFormat.Strong, TextFormat.Emphasized)),
                TextPiece("d", setOf(TextFormat.Emphasized)),
            ),
            pieces,
        )
    }

    @Test
    fun aRangeReachingPastTheTextIsClamped() {
        assertEquals(
            listOf(TextPiece("hi", setOf(TextFormat.Strong))),
            single("hi", range(TextFormat.Strong, 0, 99)),
        )
    }

    @Test
    fun anEmptyOrUnknownRangeIsIgnored() {
        assertEquals(listOf(TextPiece("hi")), single("hi", range(TextFormat.Strong, 1, 0)))
        assertNull(TextFormat.fromWireName("SOMETHING_NEW"))
    }

    @Test
    fun aLinkRangeCarriesItsAddress() {
        val pieces = single(
            "open here",
            range(TextFormat.Link, 5, 4, url = "https://komet.pw"),
        )
        assertEquals(TextTarget.Url("https://komet.pw"), pieces[1].target)
    }

    @Test
    fun anAddressInPlainTextBecomesALink() {
        val pieces = single("see https://komet.pw now")
        assertEquals(TextTarget.Url("https://komet.pw"), pieces[1].target)
        assertTrue(TextFormat.Link in pieces[1].formats)
    }

    @Test
    fun serverLinksSuppressTheClientSideDetection() {
        val pieces = single(
            "https://komet.pw and https://example.com",
            range(TextFormat.Link, 0, 16, url = "https://komet.pw"),
        )
        assertEquals(listOf(TextTarget.Url("https://komet.pw")), pieces.mapNotNull { it.target })
    }

    @Test
    fun aMentionWithAnIdOpensThatUser() {
        val pieces = single(
            "hi Bob",
            range(TextFormat.UserMention, 3, 3, entityId = 42L, entityName = "bob"),
        )
        assertEquals(TextTarget.Mention(42L), pieces[1].target)
    }

    @Test
    fun aMentionWithoutAnIdFallsBackToTheName() {
        val pieces = single(
            "hi Bob",
            range(TextFormat.UserMention, 3, 3, entityName = "bob"),
        )
        assertEquals(TextTarget.Nickname("bob"), pieces[1].target)
    }

    @Test
    fun aNicknameWrittenInTheTextIsTappable() {
        val pieces = single("ping @bob please")
        assertEquals(TextPiece("@bob", target = TextTarget.Nickname("bob")), pieces[1])
    }

    @Test
    fun anEmailAddressIsNotANickname() {
        assertEquals(listOf(TextPiece("write to me@komet.pw")), single("write to me@komet.pw"))
    }

    @Test
    fun aNicknameInsideAServerRangeIsLeftToThatRange() {
        val pieces = single(
            "ping @bob",
            range(TextFormat.UserMention, 5, 4, entityId = 7L),
        )
        assertEquals(listOf(TextTarget.Mention(7L)), pieces.mapNotNull { it.target })
    }

    @Test
    fun aQuoteBecomesItsOwnBlock() {
        val blocks = MessageFormatting.blocks(
            "before\nquoted\nafter",
            listOf(range(TextFormat.Quote, 7, 6)),
        )
        assertEquals(listOf(false, true, false), blocks.map { it.quote })
        assertEquals("before", blocks[0].pieces.single().text)
        assertEquals("quoted", blocks[1].pieces.single().text)
        assertEquals("after", blocks[2].pieces.single().text)
    }

    @Test
    fun aBlockOfNothingButNewlinesIsDropped() {
        val blocks = MessageFormatting.blocks(
            "\n\nquoted",
            listOf(range(TextFormat.Quote, 2, 6)),
        )
        assertEquals(1, blocks.size)
        assertTrue(blocks.single().quote)
    }

    @Test
    fun formattingInsideAQuoteIsKept() {
        val blocks = MessageFormatting.blocks(
            "said this",
            listOf(range(TextFormat.Quote, 0, 9), range(TextFormat.Strong, 5, 4)),
        )
        val pieces = blocks.single().pieces
        assertEquals(
            listOf(setOf(TextFormat.Quote), setOf(TextFormat.Quote, TextFormat.Strong)),
            pieces.map { it.formats },
        )
    }
}
