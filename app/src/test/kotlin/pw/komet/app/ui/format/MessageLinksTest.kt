package pw.komet.app.ui.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageLinksTest {
    private fun urls(text: String) = MessageLinks.spans(text).map { it.url }

    private fun quoted(text: String) =
        MessageLinks.spans(text).map { text.substring(it.start, it.end) }

    @Test
    fun aPlainAddressIsFound() {
        assertEquals(listOf("https://example.com/page"), urls("see https://example.com/page ok"))
    }

    @Test
    fun severalAddressesInOneMessageAreAllFound() {
        assertEquals(
            listOf("https://a.dev", "https://b.dev"),
            urls("https://a.dev and https://b.dev"),
        )
    }

    @Test
    fun anAddressWithoutASchemeGetsOne() {
        assertEquals(listOf("https://www.example.com"), urls("www.example.com"))
        assertEquals(listOf("https://max.ru/join"), urls("max.ru/join"))
    }

    @Test
    fun theAppsOwnSchemesAreLinksToo() {
        assertEquals(listOf("komet://chat/7", "max://open"), urls("komet://chat/7 max://open"))
    }

    /** The address ends where the sentence does. */
    @Test
    fun trailingPunctuationIsNotPartOfTheAddress() {
        assertEquals(listOf("https://example.com"), urls("go to https://example.com."))
        assertEquals(listOf("https://example.com/a"), urls("(https://example.com/a)"))
        assertEquals(listOf("https://example.com"), urls("«https://example.com»"))
    }

    @Test
    fun theSpanCoversExactlyTheTextItPointsAt() {
        assertEquals(listOf("https://example.com"), quoted("look: https://example.com!"))
    }

    @Test
    fun anEmailIsNotALink() {
        assertTrue(MessageLinks.spans("write to me@max.ru now").isEmpty())
    }

    @Test
    fun textWithoutAddressesHasNoSpans() {
        assertTrue(MessageLinks.spans("just a message").isEmpty())
        assertTrue(MessageLinks.spans("").isEmpty())
    }

    @Test
    fun theHostIsWhatTheCardShows() {
        assertEquals("example.com", MessageLinks.hostOf("https://example.com/a/b?c=1"))
        assertEquals("example.com", MessageLinks.hostOf("www.example.com"))
        assertNull(MessageLinks.hostOf("not a url"))
    }

    @Test
    fun wordsThatNameAnotherSiteAreCaught() {
        assertEquals("bank.ru", MessageLinks.claimedOtherHost("bank.ru", "https://evil.example/login"))
        assertEquals("bank.ru", MessageLinks.claimedOtherHost("https://bank.ru/", "https://evil.example"))
        assertEquals(null, MessageLinks.claimedOtherHost("bank.ru", "https://bank.ru/cards"))
        assertEquals(null, MessageLinks.claimedOtherHost("www.Bank.ru.", "https://bank.ru"))
        assertEquals(null, MessageLinks.claimedOtherHost("click here", "https://evil.example"))
        assertEquals(null, MessageLinks.claimedOtherHost("здесь", "https://evil.example"))
        assertEquals(null, MessageLinks.claimedOtherHost("v1.2", "https://evil.example"))
    }
}
