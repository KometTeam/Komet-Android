package pw.komet.app.data.stories

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException

class StoryFeedTest {
    private fun ring(id: Long, until: Long = 50) = StoryPreview(StoryOwner(id), totalCount = 2, lastStoryExpirationTime = until)

    @Test fun refreshingKeepsChangesThatArrivedWhileThePageWasLoading() {
        val before = listOf(ring(1), ring(2), ring(3)).associateBy { it.owner.ownerId }
        val read = ring(1).copy(readCount = 1)
        val current = StoriesState(feed = mapOf(1L to read, 3L to ring(3), 4L to ring(4)), hidden = setOf(5))
        val refreshed = current.withFeedPage(before, listOf(ring(1), ring(2), ring(5), ring(6, 8)), true, "next", 10)
        assertEquals(mapOf(1L to read, 4L to ring(4)), refreshed.feed)
        assertEquals("next", refreshed.feedCursor)
    }

    @Test fun appendReplacesDuplicatesAndExpiryDropsOnlyDueRings() {
        val current = StoriesState(feed = mapOf(1L to ring(1, 25), 2L to ring(2)), peers = mapOf(4L to ring(4, 20)))
        val next = current.withFeedPage(current.feed, listOf(ring(2, 60), ring(3, 10)), false, null, 10)
        assertEquals(setOf(1L, 2L), next.feed.keys)
        assertNull(next.feedCursor)
        assertEquals(20L, next.nextRingExpiry())
        val remaining = next.expireRings(25)
        assertEquals(mapOf(2L to ring(2, 60)), remaining.feed)
        assertTrue(remaining.peers.isEmpty())
        assertEquals(60L, remaining.nextRingExpiry())
    }

    @Test fun archiveKeepsOwnExpiredStoriesAndTheFullMarker() {
        val answer = ProtocolJson.parseToJsonElement("""{"stories":[{"owner":{"type":0,"ownerId":12},"id":1,"time":1700000000000,"expiration":3600000}],"marker":9223372036854775806}""").jsonObject
        val page = parseStoryHistory(answer, 12)
        assertTrue(page.stories.single().expiredAt(1800000000000))
        assertEquals(9223372036854775806L, page.nextMarker)
        assertThrows(SerializationException::class.java) { parseStoryHistory(answer, 13) }
    }

    @Test fun archiveDistinguishesAnEmptyPageFromAnUnreadableResponse() {
        val empty = ProtocolJson.parseToJsonElement("""{"stories":[],"marker":0}""").jsonObject
        assertEquals(StoryHistoryPage(emptyList(), null), parseStoryHistory(empty, 12))
        assertEquals(StoryHistoryPage(emptyList(), null), parseStoryHistory(ProtocolJson.parseToJsonElement("{}").jsonObject, 12))
        val invalid = ProtocolJson.parseToJsonElement("""{"stories":{}}""").jsonObject
        assertThrows(SerializationException::class.java) { parseStoryHistory(invalid, 12) }
    }

    @Test fun onlyAnUnsupportedCommandFallsBackToActiveStories() {
        assertTrue(ApiException(ApiError.Server("Unknown opcode")).isStoryHistoryUnsupported())
        assertFalse(ApiException(ApiError.Timeout).isStoryHistoryUnsupported())
        assertFalse(ApiException(ApiError.Server("Access denied")).isStoryHistoryUnsupported())
    }

    @Test
    fun theFeedsUserAuthorsAreAskedForTheirNames() {
        val feed = listOf(ring(533227359), StoryPreview(StoryOwner(-42, 2), totalCount = 1), ring(7))
        val state = StoriesState(feed = feed.associateBy { it.owner.ownerId })

        assertEquals(setOf(533227359L, 7L), state.storyAuthors())
    }
}
