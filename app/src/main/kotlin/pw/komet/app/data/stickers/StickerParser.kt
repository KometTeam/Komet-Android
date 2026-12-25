package pw.komet.app.data.stickers

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.textValue

/** A sticker pack: its cover and the ids of what it holds, in order. */
data class StickerSet(
    val id: Long,
    val name: String,
    val iconUrl: String?,
    val stickerIds: List<Long>,
    val link: String?,
)

/** One sticker; a [lottieUrl] makes it animated, [url] is its still picture. */
data class Sticker(
    val id: Long,
    val url: String,
    val lottieUrl: String?,
    val setId: Long?,
    val width: Int?,
    val height: Int?,
    val tags: List<String>,
)

/** One page of a section of ASSETS_UPDATE (27) or ASSETS_GET (26): its ids and where it goes on. */
data class AssetPage(val ids: List<Long>, val marker: Long)

/**
 * The server's sticker answers read the way the original's `StickersModule` reads them, pure so
 * that the shapes are pinned by tests. Ids come as numbers; anything else in a list is skipped.
 */
object StickerParser {
    const val FAVORITE_SETS = "FAVORITE_STICKER_SETS"
    const val FAVORITE_STICKERS = "FAVORITE_STICKERS"
    const val NEW_SETS = "NEW_STICKER_SETS"

    /** The sections of an ASSETS_UPDATE answer by id; a list key is "stickerSets" or "stickers". */
    fun section(answer: JsonObject, id: String, listKey: String): AssetPage? {
        val section = sections(answer).firstOrNull { it["id"].textValue() == id } ?: return null
        return AssetPage(ids(section[listKey]), section["marker"].longValue() ?: 0L)
    }

    /** A further page of a section, ASSETS_GET (26) `{sectionId, from, count}`. */
    fun page(answer: JsonObject, listKey: String) = AssetPage(ids(answer[listKey]), answer["marker"].longValue() ?: 0L)

    /** The recently sent stickers of the catalogue's RECENTS section; it lists other kinds too. */
    fun recents(answer: JsonObject): List<Long>? =
        sections(answer).firstOrNull { it["type"].textValue() == "RECENTS" }?.let { recentIds(it["recentsList"]) }

    fun recentIds(list: JsonElement?): List<Long> = (list as? JsonArray).orEmpty().mapNotNull { entry ->
        val item = entry as? JsonObject ?: return@mapNotNull null
        if (item["type"].textValue() != "STICKER") return@mapNotNull null
        (item["stickerId"] ?: item["id"]).longValue()
    }

    fun sets(answer: JsonObject): List<StickerSet> = objects(answer["stickerSets"]).mapNotNull { raw ->
        val id = raw["id"].longValue() ?: return@mapNotNull null
        StickerSet(
            id = id,
            name = raw["name"].textValue().orEmpty(),
            iconUrl = raw["iconUrl"].textValue()?.takeIf { it.isNotEmpty() },
            stickerIds = ids(raw["stickers"]),
            link = raw["link"].textValue()?.takeIf { it.isNotEmpty() },
        )
    }

    fun stickers(answer: JsonObject): List<Sticker> = objects(answer["stickers"]).mapNotNull { raw ->
        val id = raw["id"].longValue() ?: return@mapNotNull null
        Sticker(
            id = id,
            url = raw["url"].textValue().orEmpty(),
            lottieUrl = raw["lottieUrl"].textValue()?.takeIf { it.isNotEmpty() },
            setId = raw["setId"].longValue(),
            width = raw["width"].intValue(),
            height = raw["height"].intValue(),
            tags = (raw["tags"] as? JsonArray).orEmpty().mapNotNull { it.textValue()?.takeIf(String::isNotEmpty) },
        )
    }

    /**
     * NOTIF_ASSETS_UPDATE (150) applied to a list: ADDED puts the ids first, REMOVED drops them,
     * MOVED puts each at `position`. The ids come as `id`, `ids` or both.
     */
    fun applyListUpdate(current: List<Long>, push: JsonObject): List<Long> {
        val ids = buildList {
            push["id"].longValue()?.let(::add)
            addAll(ids(push["ids"]))
        }
        if (ids.isEmpty()) return current
        return when (push["updateType"].textValue()) {
            "ADDED" -> prepended(current, ids)
            "REMOVED" -> current - ids.toSet()
            "MOVED" -> push["position"].intValue()?.let { moved(current, ids, it) } ?: current
            else -> current
        }
    }

    /** The RECENT push: the whole list, or what was added or removed. */
    fun applyRecentsUpdate(current: List<Long>, push: JsonObject): List<Long> {
        if (push["recentsList"] !is JsonArray) return current
        val ids = recentIds(push["recentsList"])
        return when (push["updateType"].textValue()) {
            "LIST_UPDATED" -> ids
            "ADDED" -> if (ids.isEmpty()) current else prepended(current, ids)
            "REMOVED" -> if (ids.isEmpty()) current else current - ids.toSet()
            else -> current
        }
    }

    fun prepended(current: List<Long>, ids: List<Long>): List<Long> {
        val fresh = ids.toSet()
        return ids + current.filterNot { it in fresh }
    }

    private fun moved(current: List<Long>, ids: List<Long>, position: Int): List<Long> {
        val result = current.toMutableList()
        for (id in ids) {
            val from = result.indexOf(id)
            if (from == -1 || from == position) continue
            result.removeAt(from)
            result.add(position.coerceIn(0, result.size), id)
        }
        return result
    }

    private fun sections(answer: JsonObject) = objects(answer["sections"])

    private fun objects(list: JsonElement?): List<JsonObject> = (list as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    private fun ids(list: JsonElement?): List<Long> = (list as? JsonArray).orEmpty().mapNotNull { it.longValue() }
}
