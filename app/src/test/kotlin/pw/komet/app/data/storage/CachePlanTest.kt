package pw.komet.app.data.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class CachePlanTest {
    private val now = 10_000_000L

    private fun item(id: String, size: Long, ageMillis: Long, category: StorageCategory = StorageCategory.PHOTOS) =
        CacheItem(id, category, size, now - ageMillis)

    @Test
    fun theOldestGoFirstUntilTheWholeFits() {
        val items = listOf(item("new", 40, 120_000), item("old", 40, 900_000), item("mid", 40, 500_000))
        assertEquals(setOf("old"), CachePlan.trim(items, budget = 80, now = now))
        assertEquals(setOf("old", "mid"), CachePlan.trim(items, budget = 50, now = now))
    }

    @Test
    fun nothingGoesUnderTheBudgetOrWithoutOne() {
        val items = listOf(item("a", 10, 900_000), item("b", 10, 900_000))
        assertEquals(emptySet<String>(), CachePlan.trim(items, budget = 20, now = now))
        assertEquals(emptySet<String>(), CachePlan.trim(items, budget = StorageLimit.UNLIMITED, now = now))
    }

    @Test
    fun aFreshItemAndTheHistoryAreNeverTaken() {
        val items = listOf(
            item("fresh", 100, 1_000),
            item("db", 500, 900_000, StorageCategory.DATABASE),
            item("old", 30, 900_000, StorageCategory.VIDEOS),
        )
        assertEquals(setOf("old"), CachePlan.trim(items, budget = 10, now = now))
    }

    @Test
    fun aSliverIsWidenedAndTheRestGiveWay() {
        val widths = CachePlan.barWidths(listOf(1000, 1, 0, 999), usable = 100f, minPart = 3f)
        assertEquals(3f, widths[1], 0.001f)
        assertEquals(0f, widths[2], 0.001f)
        assertEquals(100f, widths.sum(), 0.01f)
        assertEquals(widths[0], widths[3] * 1000f / 999f, 0.01f)
    }

    @Test
    fun aStoredLimitStandsForItsPresetOrTheNearestBoundedOne() {
        assertEquals(2, StorageLimit.presetIndex(StorageLimit.DEFAULT))
        assertEquals(6, StorageLimit.presetIndex(StorageLimit.UNLIMITED))
        assertEquals(1, StorageLimit.presetIndex(600L * 1024 * 1024))
    }
}
