package pw.komet.app.data.chats

import kolibri.sdk.GroupInvite
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiException

class GroupInviteLinksTest {
    private val url = "https://max.ru/join/aB0_Z-x"

    @Test
    fun createUsesADecimalStringIdAndOmitsBlankTitles() {
        fun input(title: String?) = Json.parseToJsonElement(SdkChatAdmin.inviteInput(-9007199254740993L, title)).jsonObject
        assertEquals(mapOf("chat_id" to JsonPrimitive("-9007199254740993")), input(null))
        assertEquals(input(null), input(" \n "))
        assertEquals(JsonPrimitive("Our \"team\""), input("  Our \"team\"  ")["title"])
    }

    @Test
    fun additionalLinkIdentityAndOptionalFieldsSurviveMapping() {
        val invite = GroupInvite("-9007199254740993", url)
        val link = GroupInviteLink(-9007199254740993L, url, null, null)
        assertEquals(link, SdkChatAdmin.invite(invite))
        assertEquals(link.copy(joinCount = 0), SdkChatAdmin.invite(invite.copy(title = " ", joinCount = 0)))
        assertEquals(
            link.copy(title = "Team", joinCount = 4_000_000_000),
            SdkChatAdmin.invite(invite.copy(title = " Team ", joinCount = 4_000_000_000)),
        )
    }

    @Test
    fun invalidReceiptsAreNotShownOrTreatedAsSafeToRepeat() {
        val invite = GroupInvite("12", url)
        for (invalid in listOf(
            invite.copy(id = "0"), invite.copy(id = "not a number"),
            invite.copy(link = "https://max.ru/join/"), invite.copy(link = "https://example.org/join/token"),
        )) {
            assertTrue(assertThrows(ApiException::class.java) { SdkChatAdmin.invite(invalid, created = true) }.unknownDelivery)
        }
    }

    @Test
    fun onlyGroupOwnersAndAdminsWhoManageMembersOrLinksCanManageInvites() {
        fun allowed(owner: Long = 2L, bits: Int? = null, channel: Boolean = false) = ChatAdminRights(
            isChannel = channel,
            myId = 1L,
            ownerId = owner,
            admins = if (bits == null) emptyMap() else mapOf(1L to bits),
            options = setOf("MEMBERS_CAN_SEE_PRIVATE_LINK"),
        ).canManageGroupInvites
        assertTrue(allowed(owner = 1))
        assertTrue(allowed(bits = AdminRight.ManageMembers.mask))
        assertTrue(allowed(bits = AdminRight.EditLink.mask))
        assertFalse(allowed(bits = AdminRight.EditInfo.mask))
        assertFalse(allowed())
        assertFalse(allowed(owner = 1, channel = true))
    }
}
