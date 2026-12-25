package pw.komet.app.data.stories

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.textValue

internal data class StoryCounts(val views: Int, val reactions: Int)
internal data class StoryViewer(val userId: Long, val reaction: StoryReaction?)
internal data class StoryViewerPage(val viewers: List<StoryViewer>, val nextMarker: Long?)

internal enum class StoryViewerFilter(val wire: Int) { Views(0), Reactions(1) }

/** MAX 26.42 t6g, bse/dp5 and ox7/me1. These requests only apply to the account's own stories. */
internal suspend fun StoriesRepository.storyCounts(story: Story): StoryCounts {
    require(story.owner.isUser && story.owner.ownerId == ownId)
    val answer = source.stats(story.id)
    return parseStoryCounts(answer, story.id)
}

internal fun parseStoryCounts(answer: JsonObject, storyId: Long): StoryCounts {
    val stats = (answer["storyStats"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        .firstOrNull { it["storyId"].longValue() == storyId }
    return StoryCounts(stats?.get("viewsCount").intValue() ?: 0, stats?.get("reactionsCount").intValue() ?: 0)
}

internal suspend fun StoriesRepository.storyViewers(story: Story, filter: StoryViewerFilter, marker: Long?): StoryViewerPage {
    require(story.owner.isUser && story.owner.ownerId == ownId)
    val answer = source.viewers(story.id, filter.wire, marker)
    return parseStoryViewers(answer)
}

internal fun parseStoryViewers(answer: JsonObject): StoryViewerPage {
    val viewers = (answer["storyDetailedStats"] as? JsonArray).orEmpty().mapNotNull { item ->
        val raw = item as? JsonObject ?: return@mapNotNull null
        val userId = raw["userId"].longValue()?.takeIf { it != 0L } ?: return@mapNotNull null
        val reaction = (raw["reaction"] as? JsonObject)?.let {
            val id = it["id"].textValue()?.takeIf(String::isNotEmpty) ?: return@let null
            StoryReaction(id, it["reactionType"].intValue() ?: 0)
        }
        StoryViewer(userId, reaction)
    }
    return StoryViewerPage(viewers, answer["marker"].longValue()?.takeIf { it != 0L })
}
