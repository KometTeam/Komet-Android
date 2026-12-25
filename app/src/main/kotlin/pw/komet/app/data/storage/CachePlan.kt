package pw.komet.app.data.storage

/** One thing a cache holds that can go on its own. */
data class CacheItem(val id: String, val category: StorageCategory, val size: Long, val lastUsed: Long)

/**
 * Which items a pass removes, the original's `_trim` over one pool: everything clearable is
 * taken oldest use first until the whole fits [budget], never an item touched in the last
 * minute (it may still be being written or read). A [budget] of [StorageLimit.UNLIMITED] removes
 * nothing.
 */
object CachePlan {
    const val FRESH_MILLIS = 60_000L

    fun trim(items: List<CacheItem>, budget: Long, now: Long): Set<String> {
        if (budget == StorageLimit.UNLIMITED) return emptySet()
        val pool = items.filter { it.category.clearable }
        var total = pool.sumOf { it.size }
        if (total <= budget) return emptySet()
        val doomed = mutableSetOf<String>()
        for (item in pool.sortedBy { it.lastUsed }) {
            if (total <= budget) break
            if (now - item.lastUsed < FRESH_MILLIS) continue
            doomed += item.id
            total -= item.size
        }
        return doomed
    }

    /**
     * The original's bar: each visible part is its share of [usable] width, a sliver under
     * [minPart] is widened to it and the large parts give way by as much.
     */
    fun barWidths(sizes: List<Long>, usable: Float, minPart: Float): List<Float> {
        val total = sizes.sum()
        if (total == 0L) return sizes.map { 0f }
        val raw = sizes.map { usable * it / total }
        val visible = raw.filter { it > 0f }
        val small = visible.count { it < minPart }
        val largeSum = visible.filter { it >= minPart }.sum()
        val rest = usable - small * minPart
        return raw.map { width ->
            when {
                width <= 0f -> 0f
                width < minPart -> minPart
                largeSum > 0f -> width / largeSum * rest
                else -> width
            }
        }
    }
}
