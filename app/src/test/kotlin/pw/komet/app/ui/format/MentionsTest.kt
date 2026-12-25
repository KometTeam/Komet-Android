package pw.komet.app.ui.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MentionsTest {
    @Test
    fun aFreshAtOpensAnEmptyQuery() {
        assertEquals(MentionQuery(0, 1, ""), Mentions.queryAt("@", 1))
    }

    @Test
    fun theTypedWordIsTheQuery() {
        assertEquals(MentionQuery(4, 8, "bob"), Mentions.queryAt("hey @bob", 8))
    }

    @Test
    fun theCursorInsideTheWordCutsTheQuery() {
        assertEquals(MentionQuery(4, 6, "b"), Mentions.queryAt("hey @bob", 6))
    }

    @Test
    fun textWithoutAnAtHasNoQuery() {
        assertNull(Mentions.queryAt("hey bob", 7))
    }

    @Test
    fun aSpaceAfterTheAtEndsTheMention() {
        assertNull(Mentions.queryAt("@bob ", 5))
    }

    @Test
    fun anAtGluedToAWordIsNotAMention() {
        assertNull(Mentions.queryAt("mail@komet", 10))
    }

    @Test
    fun anAtOnANewLineIsAMention() {
        assertEquals(MentionQuery(4, 8, "bob"), Mentions.queryAt("hey\n@bob", 8))
    }

    @Test
    fun aCursorOutsideTheTextHasNoQuery() {
        assertNull(Mentions.queryAt("hey", 0))
        assertNull(Mentions.queryAt("hey", 9))
    }

    @Test
    fun anOverlongWordStopsBeingAQuery() {
        val long = "@" + "a".repeat(40)
        assertNull(Mentions.queryAt(long, long.length))
    }

    @Test
    fun anEmptyQueryMatchesEveryone() {
        assertTrue(Mentions.matches("Иван Петров", ""))
    }

    @Test
    fun aQueryMatchesTheStartOfTheNameOrOfAnyWord() {
        assertTrue(Mentions.matches("Иван Петров", "ив"))
        assertTrue(Mentions.matches("Иван Петров", "пет"))
    }

    @Test
    fun aQueryMatchesSomewhereInsideAsALastResort() {
        assertTrue(Mentions.matches("Иван Петров", "етр"))
        assertFalse(Mentions.matches("Иван Петров", "xyz"))
    }
}
