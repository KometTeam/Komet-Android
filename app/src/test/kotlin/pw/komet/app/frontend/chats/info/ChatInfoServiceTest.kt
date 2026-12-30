package pw.komet.app.frontend.chats.info

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ContactNamePayload
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.ContactPresencePayload
import pw.komet.app.backend.protocol.PresenceResponse
import pw.komet.app.backend.protocol.ChatInfoPayload

class ChatInfoServiceTest {
    @Test
    fun contactProfilePrefersCustomNameAndKeepsOnemeName() {
        val contact = ContactPayload(
            id = JsonPrimitive(1101L),
            phone = JsonPrimitive(70000000001L),
            baseUrl = "https://example.invalid/profile.png",
            description = "Synthetic profile",
            options = listOf("OFFICIAL"),
            names = listOf(
                ContactNamePayload(type = "ONEME", firstName = "Server", lastName = "Name"),
                ContactNamePayload(type = "CUSTOM", firstName = "Saved", lastName = "Name"),
            ),
        )

        val profile = parseContactProfiles(listOf(contact)).getValue(1101L)

        assertEquals("Saved Name", profile.name)
        assertEquals("Server Name", profile.realName)
        assertEquals("+70000000001", profile.phone)
        assertEquals("Synthetic profile", profile.bio)
        assertTrue(profile.verified)
        assertTrue(profile.saved)
    }

    @Test
    fun aCustomNameLeftOnARemovedContactDoesNotMakeItSavedOnceTheBookIsKnown() {
        val contact = ContactPayload(
            id = JsonPrimitive(3303L),
            names = listOf(
                ContactNamePayload(type = "CUSTOM", name = "Old Name"),
                ContactNamePayload(type = "ONEME", name = "Server Name"),
            ),
        )

        assertFalse(parseContactProfiles(listOf(contact), emptySet()).getValue(3303L).saved)
        assertTrue(parseContactProfiles(listOf(contact), setOf(3303L)).getValue(3303L).saved)
        assertTrue(parseContactProfiles(listOf(contact)).getValue(3303L).saved)
    }

    @Test
    fun contactProfileParsesBotAndDeletedAccount() {
        val contact = ContactPayload(
            id = JsonPrimitive(2202L),
            accountStatus = JsonPrimitive(1),
            options = listOf("BOT"),
            names = listOf(
                ContactNamePayload(type = "ONEME", name = "Synthetic bot"),
            ),
        )

        val profile = parseContactProfiles(listOf(contact)).getValue(2202L)

        assertTrue(profile.bot)
        assertTrue(profile.deleted)
        assertFalse(profile.verified)
    }

    @Test
    fun participantAndPresenceMapsUseStringIds() {
        val chat = ChatInfoPayload(
            participants = buildJsonObject {
                put("3303", 10L)
                put("4404", 20L)
            },
        )
        val payload = PresenceResponse(
            presence = mapOf(
                "3303" to ContactPresencePayload(
                    status = JsonPrimitive(1),
                    seen = JsonPrimitive(50L),
                ),
            ),
        )

        val ids = chat.participantIds()
        val presence = parsePresence(payload)

        assertEquals(listOf(3303L, 4404L), ids)
        assertEquals(1, presence.getValue(3303L).status)
        assertEquals(50L, presence.getValue(3303L).seen)
    }
}
