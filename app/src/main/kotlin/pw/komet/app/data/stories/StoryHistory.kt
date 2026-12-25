package pw.komet.app.data.stories

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.longValue

data class StoryHistoryPage(val stories: List<Story>, val nextMarker: Long?)

internal fun ApiException.isStoryHistoryUnsupported(): Boolean {
    val server = error as? ApiError.Server ?: return false
    return server.key in setOf("unknown.opcode", "opcode.unknown") || server.serverMessage.equals("Unknown opcode", ignoreCase = true)
}

internal fun parseStoryHistory(answer: JsonObject, ownId: Long): StoryHistoryPage {
    // MAX defaults an omitted collection to empty. A present collection must still be readable.
    val entries = answer["stories"]?.let { it as? JsonArray ?: throw SerializationException("Expected story history") }.orEmpty()
    val stories = entries.map { entry ->
        StoryParser.story(entry)?.takeIf { it.owner.isUser && it.owner.ownerId == ownId }
            ?: throw SerializationException("Invalid entry in own story history")
    }
    return StoryHistoryPage(stories.distinctBy { it.id }, answer["marker"].longValue()?.takeUnless { it == 0L })
}

/** MAX supplies the signed-in user's archive, including expired stories, in pages of 30. */
suspend fun StoriesRepository.storyHistory(marker: Long? = null): StoryHistoryPage {
    val answer = source.history(marker)
    return parseStoryHistory(answer, ownId)
}
