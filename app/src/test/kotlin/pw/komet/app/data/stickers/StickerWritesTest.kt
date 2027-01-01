package pw.komet.app.data.stickers

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException

class StickerWritesTest {
    private class Shelf(var pinned: List<Long>, val failure: Exception? = null, val pinsAnyway: Boolean = false) : StickerSource {
        var reads = 0
        var clears = 0
        var recentIds = emptyList<Long>()
        override suspend fun favorites(): ShelfLists = ShelfLists(emptyList(), pinned).also { reads++ }
        override suspend fun catalog() = ShelfLists(emptyList(), recentIds)
        override suspend fun sets(ids: List<Long>) = emptyList<StickerSet>()
        override suspend fun stickers(ids: List<Long>) = emptyList<Sticker>()
        override suspend fun setFavoriteSet(setId: Long, favorite: Boolean) = true
        override suspend fun setPinned(stickerId: Long, pinned: Boolean): Boolean {
            if (pinsAnyway) this.pinned = listOf(stickerId) + this.pinned
            failure?.let { throw it }
            return true
        }
        override suspend fun clearRecents(): Boolean {
            clears++
            failure?.let { throw it }
            return true
        }
        override suspend fun removeRecents(ids: List<Long>) = true
        override suspend fun setPinnedList(ids: List<Long>) = true
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test
    fun anUnconfirmedClearIsNotRepeatedWhenGifsAndEmojiRemain() = runTest {
        val source = Shelf(listOf(5L), ApiException(ApiError.Timeout, unknownDelivery = true))
        val catalog = Json.parseToJsonElement(
            """{"sections":[{"type":"RECENTS","recentsList":[{"type":"GIF","id":4},{"type":"EMOJI","id":8}]}]}""",
        ).jsonObject
        source.recentIds = requireNotNull(StickerParser.recents(catalog))
        val repository = StickerRepository(this, source)

        assertTrue(repository.clearRecents())
        assertEquals(1, source.clears)
        assertEquals(StickerShelf(pinnedIds = listOf(5L)), repository.shelf.value)
    }

    @Test
    fun anUnconfirmedClearKeepsStickersStillOnTheShelf() = runTest {
        val source = Shelf(emptyList(), ApiException(ApiError.Timeout, unknownDelivery = true))
        source.recentIds = listOf(7L)
        val repository = StickerRepository(this, source)

        assertFalse(repository.clearRecents())
        assertEquals(1, source.clears)
        assertEquals(listOf(7L), repository.shelf.value?.recentIds)
    }

    @Test
    fun aWriteLostOnTheWayIsDoneWhenTheShelfSaysSo() = runTest {
        val source = Shelf(emptyList(), ApiException(ApiError.Timeout, unknownDelivery = true), pinsAnyway = true)

        assertTrue(StickerRepository(scope, source).setPinned(5L, pinned = true))
        assertTrue(source.reads > 0)
    }

    @Test
    fun aWriteLostOnTheWayThatDidNotHappenFails() = runTest {
        val source = Shelf(emptyList(), ApiException(ApiError.Timeout, unknownDelivery = true))

        assertFalse(StickerRepository(scope, source).setPinned(5L, pinned = true))
    }

    @Test
    fun aRefusalIsAFailureWithoutLookingAgain() = runTest {
        val source = Shelf(emptyList(), ApiException(ApiError.Server("no", "asset.denied")))

        assertFalse(StickerRepository(scope, source).setPinned(5L, pinned = true))
        assertFalse(source.reads > 0)
    }
}
