package pw.komet.app.data.animoji

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.backend.Api

/** One reaction the server offers, in the order it offers them. */
data class Animoji(
    val id: Long,
    val emoji: String,
    val iconUrl: String? = null,
    /** The looping animation the picker and the quick row play. */
    val lottieUrl: String? = null,
    /** The one-shot effect played as the reaction is put on a message. */
    val playUrl: String? = null,
)

/**
 * The reactions come from the server (ASSETS_UPDATE 27 → ASSETS_GET_BY_IDS 28), never from
 * a list baked into the app: what a chat accepts is the server's set, and offering anything
 * else invites a reaction the server will not take.
 */
class AnimojiRepository(
    private val recentStore: RecentAnimojiStore? = null,
    private val source: AnimojiSource,
) {
    private val loadMutex = Mutex()

    private val _recent = MutableStateFlow(recentStore?.read().orEmpty())

    /** The animoji put into messages lately, newest first — the emoji panel's first section. */
    val recentIds: StateFlow<List<Long>> = _recent.asStateFlow()

    /** Moves [animoji] to the front of the recents, as the original's `noteUsed`. */
    fun noteUsed(animoji: Animoji) {
        val next = (listOf(animoji.id) + _recent.value.filterNot { it == animoji.id }).take(MAX_RECENTS)
        _recent.value = next
        recentStore?.write(next)
    }

    private val _animojis = MutableStateFlow(FALLBACK)
    val animojis: StateFlow<List<Animoji>> = _animojis.asStateFlow()

    private var indexed: List<Animoji>? = null
    private var byEmoji: Map<String, Animoji> = emptyMap()

    /**
     * The server's picture for [emoji], matched without the variation selector. The index is
     * rebuilt only when the set itself changes: two animoji can share an emoji, so comparing
     * sizes used to rebuild it on every call — once per cell drawn.
     */
    fun find(emoji: String): Animoji? {
        val current = _animojis.value
        if (indexed !== current) {
            byEmoji = current.reversed().associateBy { it.emoji.replace("\uFE0F", "") }
            indexed = current
        }
        return byEmoji[emoji.replace("\uFE0F", "")]
    }

    /** The row offered before the full list is opened. */
    val quick: List<Animoji> get() = _animojis.value.take(QUICK_COUNT)

    private var loaded = false

    /**
     * Waits for the session to be authorized: asking earlier fails silently, and a failed
     * attempt must not settle the fallback in place of the server's set for good.
     */
    suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return
            Api.authorized.first { it }
            val fetched = runCatching { source.catalog() }.getOrNull()
            if (fetched.isNullOrEmpty()) return
            _animojis.value = fetched
            loaded = true
        }
    }

    private companion object {
        const val QUICK_COUNT = 6
        const val MAX_RECENTS = 24

        /** Only reached when the server answers with nothing; the original's list. */
        val FALLBACK = listOf("👍", "❤️", "🔥", "🤣", "😭", "😍")
            .mapIndexed { index, emoji -> Animoji(id = -(index + 1L), emoji = emoji) }
    }
}

/** Where the recents are kept between launches: the original keeps them under `komet_recent_animoji`. */
class RecentAnimojiStore(context: android.content.Context) {
    private val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)

    fun read(): List<Long> =
        prefs.getString(KEY, null)?.split(',')?.mapNotNull(String::toLongOrNull).orEmpty()

    fun write(ids: List<Long>) {
        prefs.edit().putString(KEY, ids.joinToString(",")).apply()
    }

    private companion object {
        const val PREFS = "animoji"
        const val KEY = "komet_recent_animoji"
    }
}
