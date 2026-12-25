package pw.komet.app.data.stickers

import pw.komet.app.core.coroutines.surviving
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import pw.komet.app.backend.Api
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.protocol.textValue

/** What the panel lists: the packs in order (favourites first), pinned and recent stickers. */
data class StickerShelf(
    val setIds: List<Long> = emptyList(),
    val favoriteSetIds: List<Long> = emptyList(),
    val pinnedIds: List<Long> = emptyList(),
    val recentIds: List<Long> = emptyList(),
)

/**
 * The account's stickers, a port of the original's `StickersModule`: the catalogue of packs
 * (ASSETS_UPDATE 27 `{type: "STICKER"}`, paged on with ASSETS_GET 26), the favourite packs and
 * pinned stickers (the same request with `FAVORITE_STICKER`), and the pack and sticker details
 * (ASSETS_GET_BY_IDS 28), fetched only as something shows them. Nothing is stored: as in the
 * original, all of it is asked for again in a new session.
 *
 * Favourites are changed with ASSETS_ADD (29) / ASSETS_REMOVE (259) and applied at once; the
 * server also pushes them, and the recents, from other devices (NOTIF_ASSETS_UPDATE 150).
 */
class StickerRepository(
    private val scope: CoroutineScope,
    private val source: StickerSource,
) {
    private val loadLock = Mutex()
    private val fetchLock = Mutex()
    private var loaded = false

    private val _shelf = MutableStateFlow<StickerShelf?>(null)
    val shelf: StateFlow<StickerShelf?> = _shelf.asStateFlow()

    private val _sets = MutableStateFlow<Map<Long, StickerSet>>(emptyMap())
    val sets: StateFlow<Map<Long, StickerSet>> = _sets.asStateFlow()

    private val _stickers = MutableStateFlow<Map<Long, Sticker>>(emptyMap())
    val stickers: StateFlow<Map<Long, Sticker>> = _stickers.asStateFlow()

    private var catalogSetIds: List<Long> = emptyList()

    fun observePushes() {
        scope.launch {
            Api.pushes.filterIsInstance<ServerPush.Unsupported>().collect { push ->
                if (push.rawOpcode == Opcode.NOTIF_ASSETS_UPDATE.wireValue) surviving("sticker push") { applyPush(push.payload) }
            }
        }
    }

    /** Loads the catalogue and the favourites once; false when the server could not be asked. */
    suspend fun ensureLoaded(): Boolean {
        if (loaded) return true
        return loadLock.withLock {
            if (loaded) return@withLock true
            Api.authorized.first { it }
            val result = runCatching { load() }
            if (result.isSuccess) loaded = true
            result.isSuccess
        }
    }

    private suspend fun load() {
        val favorites = source.favorites()
        val catalog = source.catalog()
        catalogSetIds = catalog.setIds
        val ordered = (favorites.setIds + catalogSetIds).distinct()
        fetchSets(ordered)
        _shelf.value = StickerShelf(
            setIds = ordered,
            favoriteSetIds = favorites.setIds,
            pinnedIds = favorites.stickerIds,
            recentIds = catalog.stickerIds,
        )
    }

    /**
     * The stickers of [ids] not known yet, 100 to a request and four requests at a time — the
     * first search asks for every sticker of every pack, which one by one took twenty seconds.
     * Answers what is known of [ids].
     */
    suspend fun ensureStickers(ids: List<Long>): List<Sticker> {
        fetchLock.withLock {
            val missing = ids.filterNot { it in _stickers.value }.distinct()
            val gate = Semaphore(PARALLEL_REQUESTS)
            coroutineScope {
                missing.chunked(PAGE).map { batch ->
                    async {
                        val fetched = gate.withPermit { runCatching { source.stickers(batch) }.getOrNull() } ?: return@async
                        _stickers.update { known -> known + fetched.associateBy(Sticker::id) }
                    }
                }.awaitAll()
            }
        }
        val known = _stickers.value
        return ids.mapNotNull(known::get)
    }

    private suspend fun fetchSets(ids: List<Long>) = fetchLock.withLock {
        val missing = ids.filterNot { it in _sets.value }.distinct()
        for (batch in missing.chunked(PAGE)) {
            val fetched = runCatching { source.sets(batch) }.getOrNull() ?: continue
            _sets.update { known -> known + fetched.associateBy(StickerSet::id) }
        }
    }

    suspend fun ensureSet(setId: Long): StickerSet? {
        fetchSets(listOf(setId))
        return _sets.value[setId]
    }

    /** The pack a sticker belongs to, read off the sticker itself. */
    suspend fun setIdOf(stickerId: Long): Long? = ensureStickers(listOf(stickerId)).firstOrNull()?.setId

    /** Every sticker the panel can show, loaded so that a search by emoji finds them all. */
    suspend fun ensureAllStickers() {
        val shelf = _shelf.value ?: return
        val sets = _sets.value
        ensureStickers((shelf.pinnedIds + shelf.recentIds + shelf.setIds.flatMap { sets[it]?.stickerIds.orEmpty() }).distinct())
    }

    /** Stickers tagged with any of [emoji], compared without the variation selector. */
    fun searchByTags(emoji: Collection<String>): List<Sticker> {
        val targets = emoji.map(::stripVariation).toSet()
        if (targets.isEmpty()) return emptyList()
        return _stickers.value.values.filter { sticker -> sticker.tags.any { stripVariation(it) in targets } }
    }

    fun isFavoriteSet(setId: Long) = setId in _shelf.value?.favoriteSetIds.orEmpty()

    fun isPinned(stickerId: Long) = stickerId in _shelf.value?.pinnedIds.orEmpty()

    suspend fun setFavoriteSet(setId: Long, favorite: Boolean): Boolean = write(
        attempt = { source.setFavoriteSet(setId, favorite) },
        holds = { (setId in it.favoriteSetIds) == favorite },
    ) { applyFavoriteSets { if (favorite) StickerParser.prepended(it, listOf(setId)) else it - setId } }

    suspend fun setPinned(stickerId: Long, pinned: Boolean): Boolean = write(
        attempt = { source.setPinned(stickerId, pinned) },
        holds = { (stickerId in it.pinnedIds) == pinned },
    ) {
        _shelf.update { shelf ->
            shelf?.copy(pinnedIds = if (pinned) StickerParser.prepended(shelf.pinnedIds, listOf(stickerId)) else shelf.pinnedIds - stickerId)
        }
    }

    /** Every recent asset taken away, as the original's ASSETS_LIST_MODIFY `RECENT` with no ids. */
    suspend fun clearRecents(): Boolean = write(
        attempt = { source.clearRecents() },
        holds = { it.recentIds.isEmpty() },
    ) { _shelf.update { it?.copy(recentIds = emptyList()) } }

    suspend fun removeRecents(ids: Collection<Long>): Boolean {
        if (ids.isEmpty()) return true
        val gone = ids.toSet()
        return write(
            attempt = { source.removeRecents(ids.toList()) },
            holds = { shelf -> shelf.recentIds.none { it in gone } },
        ) { _shelf.update { it?.copy(recentIds = it.recentIds - gone) } }
    }

    /** The pinned stickers replaced whole. */
    suspend fun setPinnedList(ids: List<Long>): Boolean = write(
        attempt = { source.setPinnedList(ids) },
        holds = { it.pinnedIds == ids },
    ) { _shelf.update { it?.copy(pinnedIds = ids) } }

    /**
     * A write answered is applied ([applied]); one refused for sure — the server said no, or it
     * surely did not go out — is a failure. Anything else (lost on the way, no answer) may have
     * been done, so the shelf is read again and the write counts as done when it [holds].
     */
    private suspend fun write(attempt: suspend () -> Boolean, holds: (StickerShelf) -> Boolean, applied: () -> Unit): Boolean {
        val failure = try {
            val ok = attempt()
            if (ok) applied()
            return ok
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        if (StickerWrites.refused(failure)) return false
        val shelf = try {
            reread()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        return holds(shelf)
    }

    private suspend fun reread(): StickerShelf {
        val favorites = source.favorites()
        val catalog = source.catalog()
        catalogSetIds = catalog.setIds
        val shelf = StickerShelf(
            setIds = (favorites.setIds + catalogSetIds).distinct(),
            favoriteSetIds = favorites.setIds,
            pinnedIds = favorites.stickerIds,
            recentIds = catalog.stickerIds,
        )
        _shelf.value = shelf
        val missing = shelf.setIds.filterNot { it in _sets.value }
        if (missing.isNotEmpty()) scope.launch { runCatching { fetchSets(missing) } }
        return shelf
    }

    private fun applyPush(payload: JsonObject) {
        when (payload["type"].textValue()) {
            RECENT -> _shelf.update { it?.copy(recentIds = StickerParser.applyRecentsUpdate(it.recentIds, payload)) }
            FAVORITE_SET -> applyFavoriteSets { StickerParser.applyListUpdate(it, payload) }
            FAVORITE_STICKER -> _shelf.update { it?.copy(pinnedIds = StickerParser.applyListUpdate(it.pinnedIds, payload)) }
        }
        val added = _shelf.value?.favoriteSetIds.orEmpty().filterNot { it in _sets.value }
        if (added.isNotEmpty()) scope.launch { runCatching { fetchSets(added) } }
    }

    /** Favourite packs lead the list; the rest keep the catalogue's order. */
    private fun applyFavoriteSets(change: (List<Long>) -> List<Long>) {
        _shelf.update { shelf ->
            shelf ?: return@update null
            val favorites = change(shelf.favoriteSetIds)
            shelf.copy(favoriteSetIds = favorites, setIds = (favorites + catalogSetIds + shelf.setIds).distinct())
        }
    }

    private fun stripVariation(text: String) = text.replace("️", "")

    private companion object {
        const val FAVORITE_SET = "FAVORITE_STICKER_SET"
        const val FAVORITE_STICKER = "FAVORITE_STICKER"
        const val RECENT = "RECENT"
        const val PAGE = 100
        const val PARALLEL_REQUESTS = 4
    }
}

object StickerWrites {
    /** Whether [failure] says for sure that the write was not done. */
    fun refused(failure: Throwable): Boolean {
        val api = failure as? pw.komet.app.backend.ApiException ?: return false
        if (api.unknownDelivery) return false
        return when (api.error) {
            is pw.komet.app.backend.ApiError.Server,
            is pw.komet.app.backend.ApiError.Rejected,
            pw.komet.app.backend.ApiError.NotConnected,
            pw.komet.app.backend.ApiError.ConnectFailed,
            -> true
            else -> false
        }
    }
}
