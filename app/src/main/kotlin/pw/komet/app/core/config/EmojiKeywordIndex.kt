package pw.komet.app.core.config

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The emoji the reaction picker offers, with the Russian and English keywords each one
 * answers to. Loaded once from `assets/emoji_keywords.json`, the same file the Flutter
 * app ships. A port of the Dart `EmojiKeywordIndex`.
 */
object EmojiKeywordIndex {
    private class Entry(val emoji: String, val tokens: List<String>)

    private val loadMutex = Mutex()
    private val entries = ArrayList<Entry>()

    @Volatile
    private var loaded = false

    val all: List<String> get() = entries.map { it.emoji }

    suspend fun ensureLoaded(context: Context) {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return
            withContext(Dispatchers.IO) { load(context.applicationContext) }
            loaded = true
        }
    }

    /** Emoji whose keywords start with any word of the query, in catalogue order. */
    fun search(query: String): List<String> {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) return all
        val normalized = normalize(trimmed)
        val words = WORD_PATTERN.findAll(trimmed).map { it.value }.toList()
        return entries.filter { entry ->
            normalized.contains(normalize(entry.emoji)) ||
                words.any { word -> entry.tokens.any { it.startsWith(word) } }
        }.map { it.emoji }
    }

    fun normalize(emoji: String): String = emoji.replace(VARIATION_SELECTOR, "")

    private fun load(context: Context) {
        val raw = runCatching {
            context.assets.open(ASSET).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        entries.clear()
        json.keys().forEach { emoji ->
            val words = json.optString(emoji).split(' ').filter { it.isNotEmpty() }
            entries.add(Entry(emoji, words))
        }
    }

    private const val ASSET = "emoji_keywords.json"
    private const val VARIATION_SELECTOR = "️"
    private val WORD_PATTERN = Regex("[0-9a-zа-яё\\-]{2,}")
}
