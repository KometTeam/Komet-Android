package pw.komet.app.data.stickers

import kolibri.sdk.Ksdk
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.protocol.booleanValue
import pw.komet.app.backend.sdk.SdkCalls
import kolibri.sdk.Sticker as SdkSticker
import kolibri.sdk.StickerSet as SdkStickerSet

/** Two lists of a shelf: the packs and the stickers (pinned ones, or the recents). */
data class ShelfLists(val setIds: List<Long>, val stickerIds: List<Long>)

/** The sticker shelf and its lists, the packs and stickers by id; failures are thrown. */
interface StickerSource {
    /** The favourite packs and the pinned stickers, every page of both. */
    suspend fun favorites(): ShelfLists

    /** The catalogue's packs, every page, and the recently sent stickers. */
    suspend fun catalog(): ShelfLists

    suspend fun sets(ids: List<Long>): List<StickerSet>

    suspend fun stickers(ids: List<Long>): List<Sticker>

    suspend fun setFavoriteSet(setId: Long, favorite: Boolean): Boolean

    suspend fun setPinned(stickerId: Long, pinned: Boolean): Boolean

    /** Every kind of recent asset, as the original's ASSETS_LIST_MODIFY `RECENT` with no ids. */
    suspend fun clearRecents(): Boolean

    suspend fun removeRecents(ids: List<Long>): Boolean

    /** The pinned stickers replaced whole, in this order. */
    suspend fun setPinnedList(ids: List<Long>): Boolean
}

/** The same through the SDK: a section's later pages follow its marker; packs and stickers by id (opcode 28), 1000 a call. */
class SdkStickers(private val sdk: SdkCalls) : StickerSource {
    override suspend fun favorites(): ShelfLists {
        val sections = sdk.run { messagesStickerSections(Ksdk.STICKER_SHELF_FAVORITES) }.sections
        return ShelfLists(
            setIds = section(sections, StickerParser.FAVORITE_SETS, sets = true),
            stickerIds = section(sections, StickerParser.FAVORITE_STICKERS, sets = false),
        )
    }

    override suspend fun catalog(): ShelfLists {
        val sections = sdk.run { messagesStickerSections(Ksdk.STICKER_SHELF_CATALOG) }.sections
        return ShelfLists(
            setIds = section(sections, StickerParser.NEW_SETS, sets = true),
            stickerIds = sections.firstOrNull { it.kind == RECENTS }?.recentStickerIds.orEmpty().mapNotNull(String::toLongOrNull),
        )
    }

    override suspend fun sets(ids: List<Long>): List<StickerSet> =
        batches(ids).flatMap { batch -> sdk.run { messagesStickerSetsByIds(batch) }.items.mapNotNull(::set) }

    override suspend fun stickers(ids: List<Long>): List<Sticker> =
        batches(ids).flatMap { batch -> sdk.run { messagesStickersByIds(batch) }.items.mapNotNull(::sticker) }

    override suspend fun setFavoriteSet(setId: Long, favorite: Boolean): Boolean {
        sdk.run { messagesSetStickerSetFavorite(setId, if (favorite) 1 else 0) }
        return true
    }

    override suspend fun setPinned(stickerId: Long, pinned: Boolean): Boolean {
        sdk.run { messagesSetStickerPinned(stickerId, if (pinned) 1 else 0) }
        return true
    }

    override suspend fun clearRecents(): Boolean {
        sdk.run { messagesReplaceStickerList(Ksdk.STICKER_LIST_RECENT, LongArray(0)) }
        return true
    }

    override suspend fun removeRecents(ids: List<Long>): Boolean {
        sdk.run { messagesRemoveRecentStickers(ids.distinct().toLongArray()) }
        return true
    }

    override suspend fun setPinnedList(ids: List<Long>): Boolean {
        sdk.run { messagesReplaceStickerList(Ksdk.STICKER_LIST_PINNED, ids.distinct().toLongArray()) }
        return true
    }

    /** The SDK takes 1…1000 distinct positive ids a call and keeps their order. */
    private fun batches(ids: List<Long>): List<LongArray> = ids.filter { it > 0L }.distinct().chunked(BY_IDS).map(List<Long>::toLongArray)

    private suspend fun section(sections: List<kolibri.sdk.StickerSectionsSectionsItem>, id: String, sets: Boolean): List<Long> {
        val first = sections.firstOrNull { it.id == id } ?: return emptyList()
        val ids = (if (sets) first.stickerSetIds else first.stickerIds).mapNotNull(String::toLongOrNull).toMutableList()
        var marker = first.marker?.toLongOrNull()
        var pages = 0
        while (marker != null && pages++ < MAX_PAGES) {
            val from = marker
            val page = sdk.run { messagesStickerSectionPage(id, from, PAGE) }
            val before = ids.size
            ids += (if (sets) page.stickerSetIds else page.stickerIds).mapNotNull(String::toLongOrNull)
            if (ids.size == before) break
            marker = page.marker?.toLongOrNull()
        }
        return ids
    }

    companion object {
        private const val RECENTS = "RECENTS"
        private const val PAGE = 100
        private const val MAX_PAGES = 50
        private const val BY_IDS = 1000

        fun set(set: SdkStickerSet): StickerSet? = set.setId.toLongOrNull()?.let { id ->
            StickerSet(
                id = id,
                name = set.name.orEmpty(),
                iconUrl = set.iconUrl?.takeIf { it.isNotEmpty() },
                stickerIds = set.stickerIds.orEmpty().mapNotNull(String::toLongOrNull),
                link = set.link?.takeIf { it.isNotEmpty() },
            )
        }

        fun sticker(sticker: SdkSticker): Sticker? = sticker.stickerId.toLongOrNull()?.let { id ->
            Sticker(
                id = id,
                url = sticker.url.orEmpty(),
                lottieUrl = sticker.lottieUrl?.takeIf { it.isNotEmpty() },
                setId = sticker.setId?.toLongOrNull(),
                width = sticker.width?.toIntOrNull(),
                height = sticker.height?.toIntOrNull(),
                tags = sticker.tags.orEmpty().filter { it.isNotEmpty() },
            )
        }
    }
}
