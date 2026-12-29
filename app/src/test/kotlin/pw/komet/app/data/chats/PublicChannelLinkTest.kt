package pw.komet.app.data.chats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiError

class PublicChannelLinkTest {
    @Test
    fun onlyAnExplicitAllowedResponseOpensTheEditor() {
        assertEquals(PublicChannelEligibility.Allowed, PublicChannelEligibility.fromStatus("allowed"))
        assertEquals(PublicChannelEligibility.DigitalIdRequired, PublicChannelEligibility.fromStatus("digital_id_required"))
        assertEquals(PublicChannelEligibility.TooManyPublicChannels, PublicChannelEligibility.fromStatus("too_many_public_channels"))
        assertEquals(PublicChannelEligibility.Failed, PublicChannelEligibility.fromStatus("unknown"))
    }

    @Test
    fun channelLinkEditingRequiresOwnershipOrTheLinkBitNotTheMembersBit() {
        fun allowed(bits: Int? = null, owner: Long = 2L, channel: Boolean = true) = ChatAdminRights(
            isChannel = channel, myId = 1L, ownerId = owner,
            admins = if (bits == null) emptyMap() else mapOf(1L to bits),
            options = emptySet(),
        ).canEditChannelLink

        assertTrue(allowed(owner = 1L))
        assertTrue(allowed(AdminRight.EditLink.mask))
        assertTrue(allowed(AdminRight.ManageFollowers.mask))
        assertFalse(allowed(AdminRight.ManageMembers.mask or AdminRight.EditInfo.mask))
        assertFalse(allowed())
        assertFalse(allowed(owner = 1L, channel = false))
    }

    @Test
    fun onlyABarePublicNameIsCheckedAndTheServerDecidesLengthAndAvailability() {
        assertEquals(ChannelNameCheck.Empty, ChannelNameCheck.initial("", ""))
        for (invalid in listOf("two words", "привет", "name\n", "@name", "max.ru/name", "a?b", "join/code", "privacy")) {
            assertEquals(invalid, ChannelNameCheck.Invalid(), ChannelNameCheck.initial(invalid, ""))
        }
        for (name in listOf("A", "Name_42", "01234")) {
            assertEquals(name, ChannelNameCheck.Checking, ChannelNameCheck.initial(name, ""))
        }
    }

    @Test
    fun aCurrentNameIsNotSentForAConflictingAvailabilityCheck() {
        val name = ChannelNameCheck.currentName("https://max.ru/News_42/")
        assertEquals("News_42", name)
        assertEquals(name, ChannelNameCheck.currentName("News_42"))
        assertEquals("", ChannelNameCheck.currentName("https://max.ru/join/private"))
        assertEquals("", ChannelNameCheck.currentName(null))
        assertEquals(ChannelNameCheck.Current, ChannelNameCheck.initial("news_42", name))
        assertEquals(ChannelNameCheck.Checking, ChannelNameCheck.initial("news_43", name))
    }

    @Test
    fun aRefusalKeepsTheServerReasonAndTransportFailuresDoNotMarkNamesTaken() {
        assertEquals(
            ChannelNameCheck.Taken("Already used"),
            ChannelNameCheck.rejected(ApiError.Server("Already used", "link.already.used")),
        )
        assertEquals(
            ChannelNameCheck.Invalid("Too short"),
            ChannelNameCheck.rejected(ApiError.Server("Too short", "link.too.short")),
        )
        assertEquals(
            ChannelNameCheck.Taken("This name is unavailable"),
            ChannelNameCheck.rejected(ApiError.Server("This name is unavailable", "link.not.available")),
        )
        assertEquals(ChannelNameCheck.Failed("Later"), ChannelNameCheck.rejected(ApiError.Server("Later", "rate.limit")))
        assertEquals(ChannelNameCheck.Failed(), ChannelNameCheck.rejected(ApiError.NotConnected))
    }
}
