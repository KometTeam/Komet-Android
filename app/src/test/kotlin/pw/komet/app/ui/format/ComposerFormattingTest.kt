package pw.komet.app.ui.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerFormattingTest {
    private val formatting = ComposerFormatting()

    private fun spansOf(format: TextFormat) = formatting.ranges()
        .filter { it.format == format }
        .sortedBy { it.start }
        .map { it.start to it.end }

    @Test
    fun aFreshComposerCarriesNothing() {
        assertTrue(formatting.isEmpty)
        assertTrue(formatting.ranges().isEmpty())
    }

    @Test
    fun togglingOnASelectionAddsIt() {
        formatting.toggle(TextFormat.Strong, 2, 6)
        assertEquals(listOf(2 to 6), spansOf(TextFormat.Strong))
        assertTrue(formatting.isActive(TextFormat.Strong, 2, 6))
        assertTrue(formatting.isActive(TextFormat.Strong, 3, 5))
        assertFalse(formatting.isActive(TextFormat.Strong, 1, 6))
    }

    @Test
    fun togglingACoveredSelectionRemovesIt() {
        formatting.toggle(TextFormat.Strong, 0, 10)
        formatting.toggle(TextFormat.Strong, 3, 5)
        assertEquals(listOf(0 to 3, 5 to 10), spansOf(TextFormat.Strong))
    }

    @Test
    fun anEmptySelectionChangesNothing() {
        formatting.toggle(TextFormat.Strong, 4, 4)
        assertTrue(formatting.isEmpty)
        assertFalse(formatting.isActive(TextFormat.Strong, 4, 4))
    }

    @Test
    fun aFormatTheComposerDoesNotOfferIsRefused() {
        formatting.toggle(TextFormat.Link, 0, 4)
        assertTrue(formatting.isEmpty)
    }

    @Test
    fun touchingIntervalsBecomeOne() {
        formatting.toggle(TextFormat.Emphasized, 0, 3)
        formatting.toggle(TextFormat.Emphasized, 3, 6)
        assertEquals(listOf(0 to 6), spansOf(TextFormat.Emphasized))
    }

    @Test
    fun aSelectionCoveredOnlyInPartIsAddedWhole() {
        formatting.toggle(TextFormat.Strong, 0, 4)
        formatting.toggle(TextFormat.Strong, 2, 8)
        assertEquals(listOf(0 to 8), spansOf(TextFormat.Strong))
    }

    @Test
    fun formatsAreIndependentOfEachOther() {
        formatting.toggle(TextFormat.Strong, 0, 4)
        formatting.toggle(TextFormat.Emphasized, 2, 6)
        assertEquals(listOf(0 to 4), spansOf(TextFormat.Strong))
        assertEquals(listOf(2 to 6), spansOf(TextFormat.Emphasized))
    }

    @Test
    fun typingBeforeAnIntervalShiftsIt() {
        formatting.toggle(TextFormat.Strong, 4, 8)
        formatting.remap("abcdefgh", "XXabcdefgh")
        assertEquals(listOf(6 to 10), spansOf(TextFormat.Strong))
    }

    @Test
    fun typingAfterAnIntervalLeavesIt() {
        formatting.toggle(TextFormat.Strong, 0, 4)
        formatting.remap("abcdefgh", "abcdefghXX")
        assertEquals(listOf(0 to 4), spansOf(TextFormat.Strong))
    }

    @Test
    fun deletingTheFormattedTextDropsTheInterval() {
        formatting.toggle(TextFormat.Strong, 4, 8)
        formatting.remap("abcdefgh", "abcd")
        assertTrue(formatting.isEmpty)
    }

    @Test
    fun deletingPartOfAnIntervalShortensIt() {
        formatting.toggle(TextFormat.Strong, 0, 8)
        formatting.remap("abcdefgh", "abcdef")
        assertEquals(listOf(0 to 6), spansOf(TextFormat.Strong))
    }

    @Test
    fun typingInsideAnIntervalExtendsIt() {
        formatting.toggle(TextFormat.Strong, 0, 4)
        formatting.remap("abcd", "abXcd")
        assertEquals(listOf(0 to 5), spansOf(TextFormat.Strong))
    }

    /** Styling describes the run, so retyping over it keeps it; a mention names a person. */
    @Test
    fun replacingEverythingKeepsTheStylingButNotTheMention() {
        formatting.toggle(TextFormat.Strong, 0, 4)
        formatting.load(
            listOf(
                FormatRange(TextFormat.Strong, 0, 4),
                FormatRange(TextFormat.UserMention, 0, 4, entityId = 42L),
            ),
        )
        formatting.remap("abcd", "zzzz")
        assertEquals(listOf(0 to 4), spansOf(TextFormat.Strong))
        assertTrue(formatting.ranges().none { it.format == TextFormat.UserMention })
    }

    @Test
    fun anEditedMessageBringsItsFormattingBack() {
        formatting.load(
            listOf(
                FormatRange(TextFormat.Strong, 0, 4),
                FormatRange(TextFormat.Link, 5, 3, url = "https://komet.pw"),
                FormatRange(TextFormat.UserMention, 9, 3, entityId = 42L),
            ),
        )
        assertEquals(listOf(0 to 4), spansOf(TextFormat.Strong))
        assertTrue(formatting.ranges().none { it.format == TextFormat.Link })
        assertEquals(
            listOf(FormatRange(TextFormat.UserMention, 9, 3, entityId = 42L)),
            formatting.ranges().filter { it.format == TextFormat.UserMention },
        )
    }

    @Test
    fun editingOverAMentionDropsIt() {
        formatting.load(listOf(FormatRange(TextFormat.UserMention, 0, 4, entityId = 42L)))
        formatting.remap("Иван привет", "И привет")
        assertTrue(formatting.ranges().none { it.format == TextFormat.UserMention })
    }

    @Test
    fun aMentionSurvivesAnEditElsewhere() {
        formatting.load(listOf(FormatRange(TextFormat.UserMention, 5, 4, entityId = 42L)))
        formatting.remap("hey! Иван", "hey!!! Иван")
        assertEquals(
            listOf(FormatRange(TextFormat.UserMention, 7, 4, entityId = 42L)),
            formatting.ranges(),
        )
    }
}
