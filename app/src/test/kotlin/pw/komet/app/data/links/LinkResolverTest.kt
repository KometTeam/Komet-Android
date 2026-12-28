package pw.komet.app.data.links

import kolibri.sdk.Chat
import kolibri.sdk.JoinReceipt
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.LinkInfoResponse

class LinkResolverTest {
    private val url = "https://max.ru/join/aB-c_123"
    private val invite = MaxLink.parse(url) as MaxLink.Content
    private val group = ChatPayload(
        id = JsonPrimitive(-7),
        type = "CHAT",
        title = "  Team  ",
        baseIconUrl = "https://example.org/group.jpg",
        participantsCount = JsonPrimitive("23"),
    )
    private val channel = ChatPayload(id = JsonPrimitive(-8), type = "CHANNEL", access = "PRIVATE")
    private val stored = mutableListOf<ChatPayload>()
    private val calls = mutableListOf<String>()
    private var inspectError: ApiError? = null
    private var joinError: ApiException? = null
    private var receipt: LinkJoin = LinkJoin.Joined(group)
    private val source = object : LinkSource {
        override suspend fun inspectGroupInvite(url: String): ChatPayload {
            calls += "inspect $url"
            inspectError?.let { throw ApiException(it) }
            return group
        }

        override suspend fun info(url: String): LinkInfoResponse {
            calls += "resolve $url"
            return LinkInfoResponse(chat = channel)
        }

        override suspend fun join(url: String, groupInvite: Boolean): LinkJoin {
            calls += if (groupInvite) "joinGroup $url" else "joinLink $url"
            joinError?.let { throw it }
            return receipt
        }
    }
    private val resolver = LinkResolver(storeJoined = { stored += it }, source = source)

    @Test
    fun previewDoesNotJoinOrStoreEvenWithoutAnAccessFlag() = runTest {
        val link = MaxLink.parse("komet://join/aB-c_123/?utm_source=test#fragment") as MaxLink.Content
        val preview = checkNotNull((resolver.resolve(link) as ResolvedLink.Chat).invitation(link))
        assertEquals(listOf("inspect $url"), calls)
        assertTrue(stored.isEmpty())
        assertTrue(preview.group)
        assertEquals("Team", preview.title)
        assertEquals(group.baseIconUrl, preview.avatarUrl)
        assertEquals(23, preview.members)
        val joined = group.copy(status = "ACTIVE")
        receipt = LinkJoin.Joined(joined)
        assertEquals(receipt, resolver.join(preview.url, preview.chatId, preview.group))
        assertEquals(listOf("inspect $url", "joinGroup $url"), calls)
        assertEquals(listOf(joined), stored)
    }

    @Test
    fun aClosedChannelStillResolvesAndJoinsThroughTheGeneralLinkOperations() = runTest {
        inspectError = ApiError.Rejected("unsupported_capability")
        val preview = checkNotNull((resolver.resolve(invite) as ResolvedLink.Chat).invitation(invite))
        assertFalse(preview.group)
        receipt = LinkJoin.Joined(channel)
        assertEquals(receipt, resolver.join(preview.url, preview.chatId, preview.group))
        assertEquals(listOf("inspect $url", "resolve $url", "joinLink $url"), calls)
        assertEquals(listOf(channel), stored)
    }

    @Test
    fun publicLinksSkipGroupInspectionAndDoNotPrompt() = runTest {
        val link = MaxLink.parse("https://max.ru/news") as MaxLink.Content
        assertNull((resolver.resolve(link) as ResolvedLink.Chat).invitation(link))
        assertEquals(listOf("resolve ${link.url}"), calls)
        assertNull(ResolvedLink.Chat(channel.copy(access = "PUBLIC")).invitation(invite))
    }

    @Test
    fun anInspectionRefusalIsNotRetriedAsAChannel() = runTest {
        val denied = ApiError.Server("", "chat.denied")
        inspectError = denied
        assertEquals(ResolvedLink.Failed(denied), resolver.resolve(invite))
        assertEquals(listOf("inspect $url"), calls)
    }

    @Test
    fun pendingApprovalDoesNotCreateAMembershipForEitherKindOfChat() = runTest {
        receipt = SdkLinkSource.joinResult(JoinReceipt("request_submitted", Chat(id = "-7")))
        assertEquals(LinkJoin.RequestSubmitted, resolver.join(url, -7, groupInvite = true))
        assertEquals(LinkJoin.RequestSubmitted, resolver.join(url, -8))
        assertTrue(stored.isEmpty())
    }

    @Test
    fun aJoinWithUnknownDeliveryNeverFallsBackToAnotherWrite() = runTest {
        joinError = ApiException(ApiError.Timeout, unknownDelivery = true)
        assertEquals(LinkJoin.Failed(ApiError.Timeout), resolver.join(url, -7, groupInvite = true))
        assertEquals(listOf("joinGroup $url"), calls)
        assertTrue(stored.isEmpty())
    }

    @Test
    fun onlyAConfirmedJoinForThePreviewedChatCanBeStored() = runTest {
        val chat = Chat(id = "-7", rawMsgpackHex = "82a26964f9a474797065a443484154")
        receipt = SdkLinkSource.joinResult(JoinReceipt("joined", chat))
        assertEquals(LinkJoin.Failed(ApiError.MalformedResponse), resolver.join(url, -8))
        assertTrue(stored.isEmpty())
        assertEquals(receipt, resolver.join(url, -7, groupInvite = true))
        assertEquals(-7L, stored.single().resolvedId)
        assertEquals("CHAT", stored.single().type)
        assertThrows(ApiException::class.java) { SdkLinkSource.joinResult(JoinReceipt("unknown", chat)) }
    }
}
