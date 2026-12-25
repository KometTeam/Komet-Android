package pw.komet.app.data.chats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminRightsTest {
    @Test
    fun aNewGroupAdminCarriesTheHiddenBaseBitsAndNoLinkOrAdminRights() {
        val rights = AdminRights.appointDefaults(channel = false)
        assertEquals(8 or 1 or 16 or 2 or 32 or 64, rights.bits)
        assertFalse(rights.has(AdminRight.EditLink))
        assertFalse(rights.has(AdminRight.ManageAdmins))
    }

    @Test
    fun aNewChannelAdminGetsEverySwitch() {
        val rights = AdminRights.appointDefaults(channel = true)
        AdminRights.layoutOf(true).flatten().forEach { assertTrue(it.name, rights.has(it)) }
    }

    @Test
    fun aRightWhoseBitsAreSharedIsHeldOnlyWhole() {
        val members = AdminRights(0).with(AdminRight.ManageMembers, true)
        assertTrue(members.has(AdminRight.ManageMembers))
        assertFalse("followers need 2 and 128", members.has(AdminRight.ManageFollowers))
        val link = members.with(AdminRight.EditLink, true)
        assertTrue(link.has(AdminRight.ManageFollowers))
        assertFalse(link.with(AdminRight.ManageFollowers, false).has(AdminRight.ManageMembers))
    }

    @Test
    fun onlyTheBaseBitsCountAsNoRightsAtAll() {
        assertTrue(AdminRights(32 or 64).isEmptyFor(channel = false))
        assertFalse(AdminRights(32 or 64).isEmptyFor(channel = true))
        assertFalse(AdminRights(16).isEmptyFor(channel = false))
    }

    @Test
    fun invertedPermissionsReadTheBanTheOtherWayRound() {
        assertTrue(MemberPermission.EditInfo.allowedIn(emptySet()))
        assertFalse(MemberPermission.EditInfo.allowedIn(setOf("ONLY_OWNER_CAN_CHANGE_ICON_TITLE")))
        assertEquals(mapOf("ONLY_OWNER_CAN_CHANGE_ICON_TITLE" to true), MemberPermission.EditInfo.optionFor(false))
        assertFalse(MemberPermission.PinMessages.allowedIn(emptySet()))
        assertEquals(mapOf("ALL_CAN_PIN_MESSAGE" to true), MemberPermission.PinMessages.optionFor(true))
    }

    @Test
    fun anAdminMayHandOnOnlyWhatHeHolds() {
        val rights = ChatAdminRights(
            isChannel = false,
            myId = 1,
            ownerId = 9,
            admins = mapOf(1L to (AdminRight.ManageAdmins.mask or AdminRight.PinMessages.mask), 2L to 0),
            options = emptySet(),
        )
        assertTrue(rights.canGrant(AdminRight.PinMessages))
        assertFalse(rights.canGrant(AdminRight.EditInfo))
        assertTrue(rights.canEditAdmin(2))
        assertFalse("not the owner", rights.canEditAdmin(9))
        assertFalse("not himself", rights.canEditAdmin(1))
        assertEquals(listOf(9L, 1L, 2L), rights.adminIds)
    }

}
