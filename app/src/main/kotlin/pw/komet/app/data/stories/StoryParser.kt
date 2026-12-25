package pw.komet.app.data.stories

import android.util.Base64
import java.net.URI
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import pw.komet.app.backend.protocol.booleanValue
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.protocol.doubleValue
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.textValue

/** The stories half of the protocol, pure: what STORIES_LIST (208) and its kin answer. */
object StoryParser {
    fun owner(raw: JsonElement?): StoryOwner? {
        val map = raw as? JsonObject ?: return null
        val id = map["ownerId"].longValue()?.takeIf { it != 0L } ?: return null
        return StoryOwner(id, map["type"].intValue() ?: StoryOwner.USER)
    }

    fun ownerJson(owner: StoryOwner): JsonObject = buildJsonObject {
        put("ownerId", owner.ownerId)
        put("type", owner.type)
    }

    fun preview(raw: JsonElement?): StoryPreview? {
        val map = raw as? JsonObject ?: return null
        val owner = owner(map["owner"]) ?: return null
        return StoryPreview(
            owner = owner,
            updateTime = map["updateTime"].longValue() ?: 0,
            totalCount = map["totalCount"].intValue() ?: 0,
            readCount = map["readCount"].intValue() ?: 0,
            lastStoryExpirationTime = millis(map["lastStoryExpirationTime"].longValue() ?: 0),
        )
    }

    fun previews(raw: JsonElement?): List<StoryPreview> = (raw as? JsonArray).orEmpty().mapNotNull(::preview)

    fun story(raw: JsonElement?): Story? {
        val map = raw as? JsonObject ?: return null
        val owner = owner(map["owner"]) ?: return null
        val id = map["id"].longValue()?.takeIf { it != 0L } ?: return null
        val reaction = (map["reaction"] as? JsonObject)?.let { r ->
            r["id"].textValue()?.takeIf { it.isNotEmpty() }?.let { StoryReaction(it, r["reactionType"].intValue() ?: 0) }
        }
        return Story(
            id = id,
            owner = owner,
            settings = map["settings"].intValue() ?: 0,
            time = millis(map["time"].longValue() ?: 0),
            expiration = map["expiration"].longValue() ?: 0,
            media = media(map["media"]),
            reaction = reaction,
            viewsCount = map["viewsCount"].intValue(),
            reactionsCount = map["reactionsCount"].intValue(),
            linkLayers = (map["layers"] as? JsonArray).orEmpty().mapNotNull(::linkLayer),
            clientId = map["cid"].longValue(),
            blacklistIds = map["blacklistIds"]?.let { raw ->
                val ids = raw as? JsonArray ?: throw SerializationException("Expected story privacy exclusions")
                ids.map { value ->
                    val id = value as? JsonPrimitive
                    id?.takeUnless { it.isString }?.longValue()?.takeIf { it > 0 }
                        ?: throw SerializationException("Invalid story privacy exclusion")
                }
            },
        )
    }

    fun stories(raw: JsonElement?): List<Story> = (raw as? JsonArray).orEmpty().mapNotNull(::story)

    /** STORIES_SEND accepts the URL. The server supplies its own checkResult on the read side. */
    internal fun outgoingLink(link: StoryLinkLayer): JsonObject = buildJsonObject {
        put("type", 0)
        put("coordinates", buildJsonObject {
            put("x", link.x)
            put("y", link.y)
            put("w", link.width)
            put("h", link.height)
            put("rotation", link.rotation)
        })
        put("clickableLink", buildJsonObject { put("url", link.url) })
    }

    private fun linkLayer(raw: JsonElement): StoryLinkLayer? {
        val layer = raw as? JsonObject ?: return null
        if (layer["type"].intValue() != 0) return null
        val coordinates = layer["coordinates"] as? JsonObject ?: return null
        fun coordinate(name: String): Float? = coordinates[name].doubleValue()?.toFloat()?.takeIf { it.isFinite() }
        val link = layer["clickableLink"] as? JsonObject ?: return null
        val url = (link["url"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = runCatching { URI(url).let { if (it.scheme == null) URI("https://$url") else it } }.getOrNull() ?: return null
        if ((!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) || uri.rawAuthority.isNullOrBlank()) return null
        return StoryLinkLayer(
            x = coordinate("x") ?: return null,
            y = coordinate("y") ?: return null,
            width = coordinate("w")?.takeIf { it > 0 } ?: return null,
            height = coordinate("h")?.takeIf { it > 0 } ?: return null,
            rotation = if ("rotation" in coordinates) coordinate("rotation")?.takeIf { it in 0f..360f } ?: return null else 0f,
            url = uri.toString(),
            checkResult = link["checkResult"].intValue() ?: 0,
        )
    }

    /** `peerStories`: each owner's stories, oldest first as the server lists them. */
    fun peerStories(raw: JsonElement?): Map<StoryOwner, List<Story>> =
        (raw as? JsonArray).orEmpty().mapNotNull { item ->
            val map = item as? JsonObject ?: return@mapNotNull null
            val owner = owner(map["owner"]) ?: return@mapNotNull null
            owner to stories(map["stories"])
        }.toMap()

    fun media(raw: JsonElement?): StoryMedia {
        val map = raw as? JsonObject ?: return StoryMedia.Unsupported()
        val width = map["width"].intValue() ?: 0
        val height = map["height"].intValue() ?: 0
        val preview = previewBytes(map["previewData"])
        return when (map["_type"].textValue()?.uppercase()) {
            "PHOTO" -> StoryMedia.Photo(
                url = text(map, "photoUrl", "baseUrl", "url"),
                width = width,
                height = height,
                preview = preview,
            )
            "VIDEO" -> StoryMedia.Video(
                url = text(map, "MP4_1080", "MP4_720", "mp4Url", "videoUrl", "baseUrl"),
                thumbnailUrl = text(map, "thumbnail"),
                durationMs = map["duration"].longValue() ?: 0,
                width = width,
                height = height,
                preview = preview,
            )
            else -> StoryMedia.Unsupported(width, height, preview)
        }
    }

    fun config(server: Map<String, JsonElement>): StoriesConfig? {
        val map = server["stories-config"] as? JsonObject ?: if ("stories-blacklist" in server || "stories-link-limit" in server) JsonObject(emptyMap()) else return null
        val defaults = StoriesConfig()
        return StoriesConfig(
            photoDurationSeconds = map["photo-duration"].intValue()?.takeIf { it > 0 } ?: defaults.photoDurationSeconds,
            contentRefreshSeconds = map["content-refresh"].intValue()?.takeIf { it > 0 } ?: defaults.contentRefreshSeconds,
            maxStories = map["max-stories"].intValue()?.coerceAtLeast(0) ?: defaults.maxStories,
            blacklistEnabled = server["stories-blacklist"].booleanValue(),
            maxBlacklistSize = map["blacklist"].intValue()?.takeIf { it >= 0 } ?: defaults.maxBlacklistSize,
            trimLimitSeconds = map["trim-limit"].intValue()?.takeIf { it > 0 } ?: defaults.trimLimitSeconds,
            pickLimitSeconds = map["pick-duration"].intValue()?.takeIf { it > 0 } ?: defaults.pickLimitSeconds,
            linkLimit = server["stories-link-limit"].intValue()?.coerceAtLeast(0) ?: defaults.linkLimit,
        )
    }

    /** Ordered as MAX's row: rings with something unseen first, then the most recently updated. */
    fun ordered(previews: Collection<StoryPreview>): List<StoryPreview> =
        previews.filter { !it.isEmpty }.sortedWith(
            compareByDescending<StoryPreview> { it.hasUnread }.thenByDescending { it.updateTime },
        )

    fun previewJson(preview: StoryPreview): JsonObject = buildJsonObject {
        put("owner", ownerJson(preview.owner))
        put("updateTime", preview.updateTime)
        put("totalCount", preview.totalCount)
        put("readCount", preview.readCount)
        put("lastStoryExpirationTime", preview.lastStoryExpirationTime)
    }

    fun previewsJson(previews: Collection<StoryPreview>): JsonArray = buildJsonArray { previews.forEach { add(previewJson(it)) } }

    /** The server mixes seconds and milliseconds; anything below 10¹² is taken as seconds. */
    fun millis(value: Long): Long = if (value in 1 until 1_000_000_000_000L) value * 1000 else value

    private fun text(map: JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { map[it].textValue()?.takeIf(String::isNotEmpty) }

    private fun previewBytes(raw: JsonElement?): ByteArray? = when (raw) {
        is JsonArray -> raw.mapNotNull { it.intValue()?.toByte() }.toByteArray().takeIf { it.isNotEmpty() }
        is JsonPrimitive -> raw.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
            runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull()
        }
        else -> null
    }
}
