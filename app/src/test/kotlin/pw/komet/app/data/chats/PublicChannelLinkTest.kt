package pw.komet.app.data.chats

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatPayload

class PublicChannelLinkTest {
    @Test
    fun onlyAnExplicitAllowedResponseOpensTheEditor() {
        assertEquals(PublicChannelEligibility.Allowed, PublicChannelEligibility.fromStatus("allowed"))
        assertEquals(PublicChannelEligibility.DigitalIdRequired, PublicChannelEligibility.fromStatus("digital_id_required"))
        assertEquals(PublicChannelEligibility.TooManyPublicChannels, PublicChannelEligibility.fromStatus("too_many_public_channels"))
        assertEquals(PublicChannelEligibility.Failed, PublicChannelEligibility.fromStatus("unknown"))
    }

    @Test
    fun channelLinkEditingRequiresAnActiveChannelAndOwnershipEvenWithTheLinkBit() {
        fun allowed(bits: Int? = null, owner: Long = 2L, channel: Boolean = true, active: Boolean = true) = ChatAdminRights(
            isChannel = channel, myId = 1L, ownerId = owner,
            admins = if (bits == null) emptyMap() else mapOf(1L to bits),
            options = emptySet(),
            isActive = active,
        ).canEditChannelLink

        assertTrue(allowed(owner = 1L))
        assertFalse(allowed(owner = 1L, active = false))
        assertFalse(allowed(AdminRight.EditLink.mask))
        assertFalse(allowed(AdminRight.ManageFollowers.mask))
        assertFalse(allowed(AdminRight.ManageMembers.mask or AdminRight.EditInfo.mask))
        assertFalse(allowed())
        assertFalse(allowed(owner = 1L, channel = false))
    }

    @Test
    fun settingsKeepServerRulesAndFallbackOnlyForInvalidDelays() {
        assertEquals(ChannelLinkRules(true, "news_", 750), ChannelLinkRules.from(true, "news_", "750"))
        assertEquals(ChannelLinkRules(false, null, 0), ChannelLinkRules.from(false, null, "0"))
        for (invalid in listOf("", "slow", "-4", "18446744073709551615")) {
            assertEquals(ChannelLinkRules(false, null, 300), ChannelLinkRules.from(false, " ", invalid))
        }
    }

    @Test
    fun theServerFlagIsRequiredEvenForTheActiveChannelsOwner() {
        val owner = ChatAdminRights(true, 1L, 1L, emptyMap(), emptySet(), isActive = true)
        val rules = ChannelLinkRules.from(true, null, "300")
        assertTrue(rules.editableBy(owner))
        assertFalse(rules.copy(typeEditable = false).editableBy(owner))
        assertFalse(rules.editableBy(owner.copy(isActive = false)))
    }

    @Test
    fun aRequiredPrefixIsValidatedBeforeCheckingAndAloneIsNotAName() {
        fun initial(name: String) = ChannelNameCheck.initial(name, "existing", "news_")
        assertEquals(ChannelNameCheck.Current, initial("existing"))
        assertEquals(ChannelNameCheck.MissingPrefix("news_"), initial(""))
        assertEquals(ChannelNameCheck.Empty, initial("news_"))
        assertEquals(ChannelNameCheck.MissingPrefix("news_"), initial("daily"))
        assertEquals(ChannelNameCheck.Invalid(), initial("news_two words"))
        assertEquals(ChannelNameCheck.Checking, initial("news_daily"))
        assertEquals(ChannelNameCheck.Checking, ChannelNameCheck.initial("daily", "", null))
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
            ChannelNameCheck.Taken(null),
            ChannelNameCheck.rejected(ApiError.Server("This name is unavailable", "link.not.available")),
        )
        assertEquals(ChannelNameCheck.Failed("Later"), ChannelNameCheck.rejected(ApiError.Server("Later", "rate.limit")))
        assertEquals(ChannelNameCheck.Failed(), ChannelNameCheck.rejected(ApiError.NotConnected))
    }

    private val public = ChatPayload(
        id = JsonPrimitive(42L), type = "CHANNEL", status = "ACTIVE", access = "PUBLIC", link = "https://max.ru/news_daily",
    )
    private val closed = public.copy(access = "PRIVATE", link = "https://max.ru/join/invite")

    @Test
    fun publishingRenamingAndClosingStoreTheConfirmedSnapshotWithoutAnExtraRead() = runTest {
        val saved = mutableListOf<ChatPayload>()
        suspend fun apply(name: String?, previous: String?, receipt: ChatPayload) = ChannelLinkChange.apply(
            42, name, previous, write = { receipt }, reload = { error("Unexpected reload") }, store = { saved += it },
        )
        val renamed = public.copy(link = "https://max.ru/news_weekly")
        assertEquals(ChannelLinkChange.Saved, apply("news_daily", closed.link, public))
        assertEquals(ChannelLinkChange.Saved, apply("news_weekly", public.link, renamed))
        assertEquals(ChannelLinkChange.Saved, apply(null, renamed.link, closed))
        assertEquals(listOf(public, renamed, closed), saved)
    }

    @Test
    fun nameTakenAndOtherServerRefusalsNeverReplaceTheStoredChannel() = runTest {
        suspend fun reject(error: ApiError) = ChannelLinkChange.apply(
            42, "news_daily", closed.link, write = { throw ApiException(error) },
            reload = { error("Unexpected reload") }, store = { error("Unexpected write") },
        )
        val refusal = ApiError.Server("Please wait", "rate.limit")
        assertEquals(ChannelLinkChange.Taken, reject(ApiError.Server("Unavailable", "link.not.available")))
        assertEquals(ChannelLinkChange.Failed(refusal), reject(refusal))
        assertEquals(ChannelLinkChange.Failed(ApiError.NotConnected), reject(ApiError.NotConnected))
    }

    @Test
    fun uncertainDeliveryReadsOnceInsteadOfWritingAgainAndStoresTheActualResult() = runTest {
        var writes = 0
        var reads = 0
        val saved = mutableListOf<ChatPayload>()
        suspend fun uncertain(fresh: ChatPayload?) = ChannelLinkChange.apply(
            42, "news_daily", closed.link,
            write = {
                writes++
                throw ApiException(ApiError.Timeout, unknownDelivery = true)
            },
            reload = { reads++; fresh },
            store = { saved += it },
        )
        assertEquals(ChannelLinkChange.Saved, uncertain(public))
        assertEquals(ChannelLinkChange.Unconfirmed(true), uncertain(closed))
        assertEquals(ChannelLinkChange.Unconfirmed(false), uncertain(null))
        assertEquals(3, writes)
        assertEquals(3, reads)
        assertEquals(listOf(public, closed), saved)
    }

    @Test
    fun malformedOrMismatchedReceiptsCannotConfirmAChange() = runTest {
        for (receipt in listOf(
            null, public, closed.copy(id = JsonPrimitive(55L)), closed.copy(link = public.link),
            closed.copy(link = ""), closed.copy(type = "CHAT"), closed.copy(status = "LEFT"),
        )) {
            assertEquals(
                ChannelLinkChange.Unconfirmed(false),
                ChannelLinkChange.apply(
                    42, null, public.link, write = { receipt }, reload = { null }, store = { error("Unexpected write") },
                ),
            )
        }
    }
}
