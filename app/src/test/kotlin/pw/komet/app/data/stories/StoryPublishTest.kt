package pw.komet.app.data.stories

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.OutgoingAttachment
import pw.komet.app.backend.protocol.ProtocolJson

class StoryPublishTest {
    @Test
    fun publishingKeepsTheExplicitAudienceTtlAndBlacklist() {
        val media = OutgoingAttachment.photo("media")
        fun encode(audience: StoryAudience, hours: Int, excluded: List<Long>?) = ProtocolJson.encodeToJsonElement(
            StorySendRequest.serializer(), StorySendRequest.single(7, media, audience, hours, excluded),
        )
        assertEquals(
            ProtocolJson.parseToJsonElement("""{"stories":[{"cid":7,"settings":2,"expiration":86400000,"media":{"_type":"PHOTO","photoToken":"media"},"blacklistIds":[23,35]}]}"""),
            encode(StoryAudience.Contacts, 24, listOf(23, 35)),
        )
        val off = encode(StoryAudience.Everyone, 6, null)
        assertEquals(
            ProtocolJson.parseToJsonElement("""{"stories":[{"cid":7,"settings":1,"expiration":21600000,"media":{"_type":"PHOTO","photoToken":"media"}}]}"""),
            off,
        )
        assertTrue(encode(StoryAudience.Everyone, 48, emptyList()).toString().contains("\"blacklistIds\":[]"))
        assertThrows(IllegalArgumentException::class.java) { encode(StoryAudience.Contacts, 3, null) }
    }

    @Test
    fun stickersSendCoordinatesAndUrlWithoutClaimingAServerVerdict() {
        val layer = StoryLinkLayer(0.25f, 0.6f, 0.5f, 0.1f, 35f, "https://example.org/sticker", 2)
        val request = StorySendRequest.single(7, OutgoingAttachment.photo("abc"), StoryAudience.Everyone, 6, null, listOf(layer))
        val story = ProtocolJson.encodeToJsonElement(StorySendRequest.serializer(), request).jsonObject["stories"]!!.jsonArray.single().jsonObject
        assertEquals(
            ProtocolJson.parseToJsonElement("""[{"type":0,"coordinates":{"x":0.25,"y":0.6,"w":0.5,"h":0.1,"rotation":35.0},"clickableLink":{"url":"https://example.org/sticker"}}]"""),
            story["layers"],
        )
        assertEquals(1, StoriesConfig().linkLimit)
        assertEquals(0, StoryParser.config(ProtocolJson.parseToJsonElement("""{"stories-link-limit":0}""").jsonObject)?.linkLimit)
        assertEquals(3, StoryParser.config(ProtocolJson.parseToJsonElement("""{"stories-link-limit":3}""").jsonObject)?.linkLimit)
    }

    @Test
    fun malformedExclusionsNeverBecomeAnEmptyAudienceRestriction() {
        for (invalid in listOf("{}", "\"bad\"", "[\"42\"]", "[null]", "[0]", "[-2]")) {
            val story = ProtocolJson.parseToJsonElement("""{"id":11,"owner":{"ownerId":10},"blacklistIds":$invalid}""")
            assertThrows(kotlinx.serialization.SerializationException::class.java) { StoryParser.story(story) }
        }
        val server = ProtocolJson.parseToJsonElement("""{"stories-config":{"max-stories":0}}""").jsonObject
        assertEquals(0, StoryParser.config(server)?.maxStories)
    }

    @Test
    fun exclusionsAndLimitsComeFromTheServer() {
        val story = ProtocolJson.parseToJsonElement("""{"id":11,"cid":1234,"owner":{"ownerId":10},"blacklistIds":[42,17]}""")
        assertEquals(listOf(42L, 17L), StoryParser.story(story)?.blacklistIds)
        assertEquals(1234L, StoryParser.story(story)?.clientId)
        assertNull(StoryParser.story(ProtocolJson.parseToJsonElement("""{"id":11,"owner":{"ownerId":10}}"""))?.blacklistIds)
        val server = ProtocolJson.parseToJsonElement("""{"stories-blacklist":true,"stories-config":{"blacklist":3,"trim-limit":80,"pick-duration":300}}""").jsonObject
        val config = requireNotNull(StoryParser.config(server))
        assertTrue(config.blacklistEnabled)
        assertFalse(StoriesConfig().blacklistEnabled)
        assertEquals(3, config.maxBlacklistSize)
        assertEquals(80, config.trimLimitSeconds)
        assertEquals(300, config.pickLimitSeconds)
    }
}
