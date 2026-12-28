package pw.komet.app.frontend.chats.search

import kolibri.sdk.Message
import kolibri.sdk.MessageId
import kolibri.sdk.MessageSearchPage
import kolibri.sdk.MessageSearchPageItemsItem
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.R
import pw.komet.app.backend.protocol.ContactNamePayload
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.SearchChatPayload
import pw.komet.app.backend.protocol.SearchResultPayload
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.frontend.chats.chat.MessageTarget
import pw.komet.app.frontend.chats.fallbackTitleResource

class SearchServiceTest {
    @Test
    fun savedChatAndMessageHitsAlwaysUseTheLocalizedBookmarkIdentity() {
        val server = ChatPreview(0L, "Server name", avatarUrl = "server.png", isSavedMessages = true)
        for (local in listOf(server, null)) {
            val chat = searchChatPreview(0L, local) { error("Saved messages needs no metadata") }
            assertTrue(chat.isSavedMessages)
            assertNull(chat.title)
            assertNull(chat.avatarUrl)
            assertEquals(R.string.chat_title_saved_messages, chat.fallbackTitleResource)
        }
    }

    @Test
    fun messageAndPublicHitsPreferTheChatListPeerOrGroupIdentity() {
        val dialog = ChatPreview(12L, "Local alias", peerId = 24L, avatarUrl = "peer.png")
        val group = ChatPreview(-3L, "Team", avatarUrl = "team.png")
        val channel = ChatPreview(-8L, "News", isVerified = true)
        for (local in listOf(dialog, group, channel)) {
            assertSame(local, searchChatPreview(local.id, local) { error("Already in list") })
        }
        val public = PublicChatSearchHit(channel.id, "CHANNEL", "Old title", "old.png", null)
        assertSame(channel, searchChatPreview(channel.id, channel, public) { error("Already in list") })
        val unknown = searchChatPreview(public.id, null, public) { null }
        assertEquals(public.title, unknown.title)
        assertEquals(public.avatarUrl, unknown.avatarUrl)
    }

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
    fun messageSearchUsesTypedItemsAndSkipsMissingIdentitiesButKeepsSavedMessages() {
        val valid = MessageSearchPageItemsItem(
            chatId = "-2002",
            message = Message(
                id = MessageId("number", "3003"),
                text = "Synthetic message",
                time = "4004",
            ),
            highlights = listOf("message", "  "),
        )
        val page = MessageSearchPage(
            items = listOf(
                valid,
                valid.copy(chatId = "bad"),
                valid.copy(message = valid.message.copy(id = MessageId("string", " "))),
                valid.copy(chatId = "0", message = Message(MessageId("number", "131072"))),
            ),
            nextCursor = " 章/1+== ",
        )

        val result = parseMessageSearch(page)

        assertEquals(" 章/1+== ", result.nextCursor)
        assertEquals(listOf(-2002L, 0L), result.hits.map { it.chatId })
        assertEquals(MessageTarget("3003", 4004L), result.hits.first().target)
        assertEquals("Synthetic message", result.hits.first().text)
        assertEquals(listOf("message"), result.hits.first().highlights)
        assertEquals(MessageTarget("131072", 2L), result.hits.last().target)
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
