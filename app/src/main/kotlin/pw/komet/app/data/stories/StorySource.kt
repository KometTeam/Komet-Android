package pw.komet.app.data.stories

import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.ApiError
import kolibri.sdk.Ksdk
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire
import kolibri.sdk.Story as SdkStory
import kolibri.sdk.StoryOwner as SdkStoryOwner
import kolibri.sdk.StoryPreview as SdkStoryPreview

/**
 * The story reads and the small story actions, each answer in the server's shape that
 * [StoryParser] and its neighbours read; failures are thrown as `ApiException`.
 */
interface StorySource {
    /**
     * STORIES_SEND for one story: [excluded] null leaves the server's default, [hours] its life.
     * The answer holds `stories` (and `storiesPreview` when the server sends it).
     */
    suspend fun publish(
        cid: Long, media: StoryUpload, audience: StoryAudience, hours: Int, excluded: List<Long>?, links: List<StoryLinkLayer>,
    ): JsonObject

    /** STORIES_EDIT with [request] as `storyAudienceRequest` builds it; the answer holds `story`. */
    suspend fun edit(request: JsonObject): JsonObject

    /** STORIES_LIST: `storiesPreviews` and the next `cursor`. */
    suspend fun feed(cursor: String, count: Int): JsonObject

    /** STORIES_GET_BY_STORY_ID: `stories`. */
    suspend fun byId(owner: StoryOwner, storyId: Long): JsonObject

    suspend fun save(owner: StoryOwner, storyId: Long, destination: String): Long

    /** STORIES_LIST_BY_OWNER_ID, or with [includeStories] STORIES_GET_BY_OWNER_ID: `storiesPreviews`, `peerStories`. */
    suspend fun owners(owners: List<StoryOwner>, includeStories: Boolean): JsonObject

    suspend fun mark(owner: StoryOwner, storyId: Long)

    suspend fun react(owner: StoryOwner, storyId: Long, reaction: StoryReaction?)

    suspend fun setAuthorHidden(ownerId: Long, hidden: Boolean)

    suspend fun delete(storyId: Long)

    /** STORIES_GET_STATS: `storyStats`. */
    suspend fun stats(storyId: Long): JsonObject

    /** STORIES_GET_DETAILED_STATS: `storyDetailedStats` and the next `marker`. */
    suspend fun viewers(storyId: Long, filter: Int, marker: Long?): JsonObject

    /** STORIES_HISTORY_GET_BY_OWNER_ID: `stories` and the next `marker`. */
    suspend fun history(marker: Long?): JsonObject
}

/**
 * The SDK's stories written back in the server's shape: a story from its raw answer, a preview
 * (typed only) field by field. Owners with their stories are read one owner at a time, since
 * the SDK has no batch for them; the archive keeps the SDK's page size.
 */
class SdkStorySource(private val sdk: SdkCalls) : StorySource {

    /** `storiesPublishWithLinks`, which uploads the file, with the links and the exclusions in one request. */
    override suspend fun publish(
        cid: Long, media: StoryUpload, audience: StoryAudience, hours: Int, excluded: List<Long>?, links: List<StoryLinkLayer>,
    ): JsonObject {
        val file = media
        val input = buildJsonObject {
            put("kind", if (file.video) "video" else "photo")
            put("path", file.path)
            put(
                "link_layers",
                JsonArray(
                    links.map { link ->
                        buildJsonObject {
                            put("url", link.url)
                            put(
                                "coordinates",
                                buildJsonObject {
                                    put("x", link.x)
                                    put("y", link.y)
                                    put("w", link.width)
                                    put("h", link.height)
                                    put("rotation", link.rotation)
                                },
                            )
                        }
                    },
                ),
            )
            excluded?.takeIf { it.isNotEmpty() }?.let { ids -> put("excluded_user_ids", JsonArray(ids.map { JsonPrimitive(it.toString()) })) }
        }.toString()
        val story = sdk.run { storiesPublishWithLinks(input, cid, hours * 3_600_000, audience.settings) }
        return buildJsonObject { put("stories", JsonArray(listOf(story(story)))) }
    }

    /**
     * `storiesSetVisibility` changes the audience and the exclusions apart: an audience the edit kept
     * is `STORY_AUDIENCE_KEEP`, and exclusions it did not touch are null, so the server keeps both.
     */
    override suspend fun edit(request: JsonObject): JsonObject {
        val storyId = request["storyId"].longValue() ?: throw ApiException(ApiError.MalformedResponse)
        val settings = request["settings"].intValue() ?: throw ApiException(ApiError.MalformedResponse)
        val audience = when {
            request["keepAudience"]?.jsonPrimitive?.booleanOrNull == true -> Ksdk.STORY_AUDIENCE_KEEP
            settings and StoryAudience.Contacts.settings != 0 -> StoryAudience.Contacts.settings
            else -> StoryAudience.Everyone.settings
        }
        val excluded = (request["blacklistIds"] as? JsonArray)?.mapNotNull { it.longValue() }?.toLongArray()
        val story = sdk.run { storiesSetVisibility(storyId, audience, excluded) }
        return buildJsonObject { put("story", story(story)) }
    }

    override suspend fun feed(cursor: String, count: Int): JsonObject {
        val page = sdk.run { storiesFeed(cursor.takeUnless { it == INITIAL_CURSOR }, count) }
        return buildJsonObject {
            put("storiesPreviews", JsonArray(page.previews.map(::preview)))
            page.nextCursor?.let { put("cursor", it) }
        }
    }

    override suspend fun byId(owner: StoryOwner, storyId: Long): JsonObject {
        val story = sdk.run { storiesGet(kind(owner), owner.ownerId, storyId) }
        return buildJsonObject { put("stories", JsonArray(listOf(story(story)))) }
    }

    override suspend fun save(owner: StoryOwner, storyId: Long, destination: String): Long {
        val receipt = sdk.run { storiesSave(kind(owner), owner.ownerId, storyId, destination) }
        return receipt.bytesWritten.toLongOrNull() ?: throw ApiException(ApiError.MalformedResponse)
    }

    override suspend fun owners(owners: List<StoryOwner>, includeStories: Boolean): JsonObject {
        if (!includeStories) {
            val ids = buildJsonArray { owners.forEach { add(owner(it)) } }
            val batch = sdk.run { storiesPreviews(ids.toString()) }
            return buildJsonObject { put("storiesPreviews", JsonArray(batch.previews.map(::preview))) }
        }
        val feeds = owners.map { owner -> owner to sdk.run { storiesByOwner(kind(owner), owner.ownerId) } }
        return buildJsonObject {
            put("storiesPreviews", JsonArray(feeds.flatMap { (_, feed) -> feed.previews.map(::preview) }))
            put(
                "peerStories",
                JsonArray(
                    feeds.map { (owner, feed) ->
                        buildJsonObject {
                            put("owner", StoryParser.ownerJson(owner))
                            put("stories", JsonArray(feed.stories.map(::story)))
                        }
                    },
                ),
            )
        }
    }

    override suspend fun mark(owner: StoryOwner, storyId: Long) {
        sdk.run { storiesMarkViewed(kind(owner), owner.ownerId, storyId) }
    }

    override suspend fun react(owner: StoryOwner, storyId: Long, reaction: StoryReaction?) {
        val kind = when {
            reaction == null -> Ksdk.STORY_REACTION_REMOVE
            reaction.reactionType == STICKER -> Ksdk.STORY_REACTION_STICKER
            else -> Ksdk.STORY_REACTION_EMOJI
        }
        sdk.run { storiesSetReaction(kind(owner), owner.ownerId, storyId, kind, reaction?.id) }
    }

    override suspend fun setAuthorHidden(ownerId: Long, hidden: Boolean) {
        sdk.run { storiesSetAuthorHidden(ownerId, if (hidden) 1 else 0) }
    }

    override suspend fun delete(storyId: Long) {
        sdk.run { storiesDelete(storyId) }
    }

    override suspend fun stats(storyId: Long): JsonObject {
        val batch = sdk.run { storiesStats(longArrayOf(storyId)) }
        return buildJsonObject {
            put(
                "storyStats",
                JsonArray(
                    batch.items.map { item ->
                        buildJsonObject {
                            put("storyId", item.storyId.toLongOrNull() ?: 0L)
                            item.viewsCount?.let { put("viewsCount", it) }
                            item.reactionsCount?.let { put("reactionsCount", it) }
                        }
                    },
                ),
            )
        }
    }

    override suspend fun viewers(storyId: Long, filter: Int, marker: Long?): JsonObject {
        val page = sdk.run { storiesDetailedStats(storyId, filter, marker ?: 0L) }
        return buildJsonObject {
            put(
                "storyDetailedStats",
                JsonArray(
                    page.items.map { item ->
                        buildJsonObject {
                            put("userId", item.userId.toLongOrNull() ?: 0L)
                            item.reaction?.let { reaction ->
                                put(
                                    "reaction",
                                    buildJsonObject {
                                        put("id", reaction.id)
                                        put("reactionType", if (reaction.kind == "sticker") STICKER else EMOJI)
                                    },
                                )
                            }
                        }
                    },
                ),
            )
            page.nextMarker?.toLongOrNull()?.let { put("marker", it) }
        }
    }

    override suspend fun history(marker: Long?): JsonObject {
        val page = sdk.run { storiesArchive(marker ?: 0L) }
        return buildJsonObject {
            put("stories", JsonArray(page.stories.map(::story)))
            page.nextMarker?.toLongOrNull()?.let { put("marker", it) }
        }
    }

    companion object {
        const val INITIAL_CURSOR = "0"
        private const val EMOJI = 0
        private const val STICKER = 1

        fun kind(owner: StoryOwner): Int = owner.type

        fun owner(owner: StoryOwner): JsonObject = buildJsonObject {
            put(
                "kind",
                when (owner.type) {
                    Ksdk.STORY_OWNER_CHAT -> "chat"
                    Ksdk.STORY_OWNER_CHANNEL -> "channel"
                    else -> "user"
                },
            )
            put("id", owner.ownerId.toString())
        }

        fun owner(owner: SdkStoryOwner): JsonObject = buildJsonObject {
            put("ownerId", owner.id.toLongOrNull() ?: 0L)
            put(
                "type",
                when (owner.kind) {
                    "chat" -> Ksdk.STORY_OWNER_CHAT
                    "channel" -> Ksdk.STORY_OWNER_CHANNEL
                    else -> Ksdk.STORY_OWNER_USER
                },
            )
        }

        fun preview(preview: SdkStoryPreview): JsonObject = buildJsonObject {
            put("owner", owner(preview.owner))
            preview.totalCount?.let { put("totalCount", it) }
            preview.readCount?.let { put("readCount", it) }
            number(preview.updateTime)?.let { put("updateTime", it) }
            number(preview.lastStoryUpdateTime)?.let { put("lastStoryUpdateTime", it) }
            number(preview.lastStoryExpirationTime)?.let { put("lastStoryExpirationTime", it) }
        }

        fun story(story: SdkStory): JsonElement = SdkWire.decode(story.rawMsgpackHex)

        /** Beside an edit request, the exclusions the story holds now, for a source that must name them all. */

        private fun number(text: String?): Long? = text?.toLongOrNull()
    }
}
