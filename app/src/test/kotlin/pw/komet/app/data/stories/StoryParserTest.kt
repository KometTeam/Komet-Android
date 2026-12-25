package pw.komet.app.data.stories

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryParserTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun aFeedAnswerGivesRingsInMaxsOrder() {
        val answer = json(
            """
            {"storiesPreviews":[
              {"owner":{"ownerId":1,"type":0},"updateTime":300,"totalCount":2,"readCount":2,"lastStoryExpirationTime":1900000000},
              {"owner":{"ownerId":2,"type":0},"updateTime":100,"totalCount":3,"readCount":1},
              {"owner":{"ownerId":3,"type":0},"updateTime":200,"totalCount":1,"readCount":0},
              {"owner":{"ownerId":4,"type":0},"updateTime":900,"totalCount":0,"readCount":0},
              {"owner":{"ownerId":0}}
            ]}
            """,
        )
        val previews = StoryParser.previews(answer["storiesPreviews"])
        assertEquals(listOf(1L, 2L, 3L, 4L), previews.map { it.owner.ownerId })
        assertEquals(1_900_000_000_000L, previews[0].lastStoryExpirationTime)
        assertEquals(listOf(3L, 2L, 1L), StoryParser.ordered(previews).map { it.owner.ownerId })
    }

    @Test
    fun storiesKeepTheirMediaSettingsAndReaction() {
        val answer = json(
            """
            {"peerStories":[{"owner":{"ownerId":7,"type":0},"stories":[
              {"id":11,"owner":{"ownerId":7,"type":0},"settings":72,"time":1700000000,"expiration":86400000,
               "media":{"_type":"PHOTO","baseUrl":"https://i/1","width":1080,"height":1920},
               "reaction":{"reactionType":0,"id":"❤️"}},
              {"id":12,"owner":{"ownerId":7,"type":0},"time":1700000100000,"expiration":86400000,
               "media":{"_type":"VIDEO","MP4_720":"https://v/720","mp4Url":"https://v/x","thumbnail":"https://t","duration":15000}},
              {"id":13,"owner":{"ownerId":7},"media":{"_type":"TEXT"}}
            ]}]}
            """,
        )
        val stories = StoryParser.peerStories(answer["peerStories"]).getValue(StoryOwner(7))
        assertEquals(listOf(11L, 12L, 13L), stories.map { it.id })
        val photo = stories[0]
        assertEquals(StoryMedia.Photo("https://i/1", 1080, 1920, null), photo.media)
        assertEquals("❤️", photo.reaction?.id)
        assertFalse(photo.allowsReplies)
        assertFalse(photo.allowsSaving)
        assertTrue(photo.allowsReactions)
        assertEquals(1_700_000_000_000L + 86_400_000L, photo.expiresAt)
        val video = stories[1].media as StoryMedia.Video
        assertEquals("https://v/720", video.url)
        assertEquals(15_000L, video.durationMs)
        assertTrue(stories[2].media is StoryMedia.Unsupported)
    }

    @Test
    fun linkLayersUseTheCardCenterRotationAndServerCheckFlags() {
        val answer = json(
            """
            {"id":41,"owner":{"ownerId":7},"layers":[
              {"type":0,"coordinates":{"x":0.2,"y":0.5,"w":0.8,"h":0.1,"rotation":90},
               "clickableLink":{"url":"https://example.org/sticker","checkResult":2}},
              {"type":0,"coordinates":{"x":0.2,"y":0.5,"w":0.2,"h":0.2},
               "clickableLink":{"url":"example.org/blocked","checkResult":3}},
              {"type":0,"coordinates":{"x":0.9,"y":0.5,"w":0.2,"h":0.2},"clickableLink":{"url":"https://example.org/ask"}},
              {"type":1,"coordinates":{"x":0,"y":0,"w":1,"h":1},"clickableLink":{"url":"https://example.org/other"}},
              {"type":0,"coordinates":{"x":0,"y":0,"w":0,"h":1},"clickableLink":{"url":"https://example.org/empty"}},
              {"type":0,"coordinates":{"x":0,"y":0,"w":1,"h":1,"rotation":361},"clickableLink":{"url":"https://example.org/angle"}},
              {"type":0,"coordinates":{"x":0,"y":0,"w":1,"h":1},"clickableLink":{"url":"intent://example.org"}},
              {"type":0,"coordinates":{"x":0,"y":0,"w":1,"h":1}},
              {"type":0,"clickableLink":{"url":"https://example.org/no-geometry"}}
            ]}
            """,
        )
        val links = StoryParser.story(answer)!!.linkLayers
        assertEquals(3, links.size)
        val rotated = links[0]
        assertTrue(rotated.trusted)
        assertTrue(rotated.contains(20f, 130f, 100, 200))
        assertFalse(rotated.contains(50f, 100f, 100, 200))
        assertEquals("https://example.org/blocked", links.last { it.contains(20f, 100f, 100, 200) }.url)
        assertTrue(links[1].blocked)
        assertFalse(links[1].trusted)
        assertFalse(links[2].blocked)
        assertFalse(links[2].trusted)
    }

    @Test
    fun theConfigFallsBackToMaxsDefaults() {
        val server = json("""{"stories-config":{"photo-duration":5}}""")
        val config = StoryParser.config(server)!!
        assertEquals(5, config.photoDurationSeconds)
        assertEquals(30, config.maxStories)
        assertNull(StoryParser.config(json("{}")))
        assertEquals(8, StoriesConfig().photoDurationSeconds)
    }

    @Test
    fun theFeedSurvivesARoundTrip() {
        val preview = StoryPreview(StoryOwner(5, 0), 10, 3, 1, 1_900_000_000_000L)
        val again = StoryParser.previews(StoryParser.previewsJson(listOf(preview)))
        assertEquals(listOf(preview), again)
    }
}
