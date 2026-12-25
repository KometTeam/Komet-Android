package pw.komet.app.frontend.chats.chat.attach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollDraftTest {
    @Test
    fun aPollNeedsAQuestionAndTwoFilledAnswers() {
        assertNull(PollDraft.of("  ", listOf("a", "b"), multiple = false, anonymous = true))
        assertNull(PollDraft.of("Q", listOf("a", "  "), multiple = false, anonymous = true))
        assertEquals(
            PollDraft("Q", listOf("a", "c"), multiple = false, anonymous = true),
            PollDraft.of(" Q ", listOf(" a ", "", "c"), multiple = false, anonymous = true),
        )
    }

    @Test
    fun settingsPackMultipleAsOneAndAnonymousAsFour() {
        assertEquals(0, PollDraft("Q", listOf("a", "b"), multiple = false, anonymous = false).settings)
        assertEquals(2, PollDraft("Q", listOf("a", "b"), multiple = true, anonymous = false).settings)
        assertEquals(1, PollDraft("Q", listOf("a", "b"), multiple = false, anonymous = true).settings)
        assertEquals(3, PollDraft("Q", listOf("a", "b"), multiple = true, anonymous = true).settings)
    }
}
