package pw.komet.app.frontend.chats.search

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pw.komet.app.backend.protocol.ContactNamePayload
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.SearchChatPayload
import pw.komet.app.backend.protocol.SearchMessagePayload
import pw.komet.app.backend.protocol.SearchResultPayload

class SearchServiceTest {
    @Test
    fun phoneCandidateNormalizesSupportedInput() {
        assertEquals("+70001234567", phoneCandidate("+7 (000) 123-45-67"))
        assertNull(phoneCandidate("name"))
        assertNull(phoneCandidate("1234"))
    }

    @Test
    fun publicSearchParsesChatResult() {
        val payload = listOf(
            SearchResultPayload(
                chat = SearchChatPayload(
                    id = JsonPrimitive(-1001L),
                    type = "CHANNEL",
                    title = "Synthetic channel",
                    baseIconUrl = "https://example.invalid/avatar.png",
                    link = "synthetic",
                ),
            ),
        )

        val result = parsePublicSearch(payload)

        assertEquals(1, result.size)
        assertEquals(-1001L, result.single().id)
        assertEquals("CHANNEL", result.single().type)
        assertEquals("Synthetic channel", result.single().title)
        assertEquals("@synthetic", result.single().subtitle)
    }

    @Test
    fun theServerSendsTheWholeAddressButThePublicNameIsShown() {
        val payload = listOf(
            SearchResultPayload(chat = SearchChatPayload(id = JsonPrimitive(-7L), title = "News", link = "https://max.ru/bbbreaking")),
        )
        assertEquals("@bbbreaking", parsePublicSearch(payload).single().subtitle)
    }

    @Test
    fun messageSearchSkipsRowsWithoutChat() {
        val valid = SearchResultPayload(
            chatId = JsonPrimitive(2002L),
            message = SearchMessagePayload(
                id = JsonPrimitive(3003L),
                text = "Synthetic message",
                time = JsonPrimitive(4004L),
                sender = JsonPrimitive(5005L),
            ),
        )
        val invalid = SearchResultPayload(message = SearchMessagePayload(text = "Ignored"))
        val payload = listOf(valid, invalid)

        val result = parseMessageSearch(payload)

        assertEquals(1, result.size)
        assertEquals(2002L, result.single().chatId)
        assertEquals("3003", result.single().messageId)
        assertEquals("Synthetic message", result.single().text)
    }

    @Test
    fun messageSearchTreatsJsonNullIdAsMissing() {
        val payload = listOf(
            SearchResultPayload(
                chatId = JsonPrimitive(2002L),
                message = SearchMessagePayload(id = JsonNull),
            ),
        )

        val result = parseMessageSearch(payload)

        assertNull(result.single().messageId)
    }

    @Test
    fun phoneSearchPrefersOnemeName() {
        val contact = ContactPayload(
            id = JsonPrimitive(6006L),
            phone = JsonPrimitive(70000000000L),
            names = listOf(
                ContactNamePayload(type = "BOOK", firstName = "Local"),
                ContactNamePayload(type = "ONEME", firstName = "Synthetic", lastName = "User"),
            ),
        )

        val result = parsePhoneSearch(contact, "+70000000000")

        assertEquals(6006L, result?.id)
        assertEquals("Synthetic User", result?.name)
        assertEquals("+70000000000", result?.phone)
    }
}
