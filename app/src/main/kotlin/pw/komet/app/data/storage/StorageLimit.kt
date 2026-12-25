package pw.komet.app.data.storage

import android.content.Context

/** The original's `AppCacheLimit`: the ceiling over everything evictable, 0 meaning none. */
object StorageLimit {
    const val UNLIMITED = 0L
    private const val MB = 1024L * 1024L
    const val DEFAULT = 1024L * MB

    val presets = listOf(250 * MB, 500 * MB, 1024 * MB, 2048 * MB, 5120 * MB, 10240 * MB, UNLIMITED)

    private const val PREFS = "komet_storage"
    private const val KEY = "media_cache_limit_bytes"

    fun get(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY, DEFAULT)

    fun set(context: Context, limit: Long) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY, limit).apply()
    }

    /** The preset a stored value stands for: itself, or the nearest of the bounded ones. */
    fun presetIndex(limit: Long): Int {
        val exact = presets.indexOf(limit)
        if (exact >= 0) return exact
        return presets.indices
            .filter { presets[it] != UNLIMITED }
            .minBy { kotlin.math.abs(presets[it] - limit) }
    }
}
