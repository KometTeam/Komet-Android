package pw.komet.app.data.stories

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class StoryStatisticsTest {
    @Test
    fun countersBelongToTheRequestedStory() {
        val answer = Json.parseToJsonElement(
            """{"storyStats":[{"storyId":8,"viewsCount":19},{"storyId":7,"viewsCount":4,"reactionsCount":2}]}""",
        ).jsonObject
        assertEquals(StoryCounts(4, 2), parseStoryCounts(answer, 7))
        assertEquals(StoryCounts(19, 0), parseStoryCounts(answer, 8))
        assertEquals(StoryCounts(0, 0), parseStoryCounts(answer, 99))
    }

    @Test
    fun viewerPageKeepsUnreactedViewersEmojiStickersAndTheFullCursor() {
        val answer = Json.parseToJsonElement(
            """{"storyDetailedStats":[{"userId":1},{"userId":2,"reaction":{"reactionType":0,"id":"❤️"}},
                {"userId":3,"reaction":{"reactionType":1,"id":"2345"}},{"userId":0},{}],"marker":9223372036854000000}""",
        ).jsonObject
        val page = parseStoryViewers(answer)
        assertEquals(
            listOf(StoryViewer(1, null), StoryViewer(2, StoryReaction("❤️")), StoryViewer(3, StoryReaction("2345", 1))),
            page.viewers,
        )
        assertEquals(9223372036854000000L, page.nextMarker)
        assertNull(parseStoryViewers(Json.parseToJsonElement("""{"marker":0}""").jsonObject).nextMarker)
        assertNull(parseStoryViewers(Json.parseToJsonElement("{}").jsonObject).nextMarker)
        assertEquals(0, StoryViewerFilter.Views.wire)
        assertEquals(1, StoryViewerFilter.Reactions.wire)
    }

    @Test
    fun changingAnAudiencePreservesKnownRestrictionsAndUnknownServerFlags() {
        val restrictions = Story.SAVING_OFF or Story.COMPLAINTS_OFF or 0x10000
        assertEquals(restrictions or 2, storyAudienceSettings(restrictions or 1, StoryAudience.Contacts))
        assertEquals(restrictions or 1, storyAudienceSettings(restrictions or 2, StoryAudience.Everyone))
    }

    @Test
    fun audienceEditsOmitUntouchedExclusionsAndKeepCurrentServerRestrictions() {
        val initial = Story(8, StoryOwner(1), settings = 1, blacklistIds = listOf(10, 20))
        val latest = initial.copy(settings = 1 or Story.SAVING_OFF, blacklistIds = listOf(10, 30))
        val request = storyAudienceRequest(initial, latest, StoryAudience.Contacts, setOf(20, 10))
        assertEquals(Json.parseToJsonElement("""{"storyId":8,"settings":66}"""), request)
    }

    @Test
    fun addingAndClearingExclusionsPreserveAnIndependentlyChangedAudience() {
        val original = Story(8, StoryOwner(1), settings = 1, blacklistIds = listOf(10))
        val current = original.copy(settings = 2 or Story.SAVING_OFF)
        assertEquals(
            Json.parseToJsonElement("""{"storyId":8,"settings":66,"keepAudience":true,"blacklistIds":[10,20]}"""),
            storyAudienceRequest(original, current, StoryAudience.Everyone, setOf(10, 20)),
        )
        assertEquals(
            Json.parseToJsonElement("""{"storyId":8,"settings":66,"keepAudience":true,"blacklistIds":[]}"""),
            storyAudienceRequest(original, current, StoryAudience.Everyone, emptySet()),
        )
    }

    @Test
    fun conflictingExclusionsStopTheEditAndAnAlreadyAppliedRetryOmitsTheList() {
        val initial = Story(8, StoryOwner(1), settings = 1, blacklistIds = listOf(10))
        val latest = initial.copy(blacklistIds = listOf(30, 40))
        assertThrows(StoryAudienceConflict::class.java) {
            storyAudienceRequest(initial, latest, StoryAudience.Contacts, setOf(20))
        }
        val request = storyAudienceRequest(initial, latest, StoryAudience.Contacts, setOf(40, 30))
        assertEquals(Json.parseToJsonElement("""{"storyId":8,"settings":2}"""), request)
    }
}
