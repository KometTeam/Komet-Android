package pw.komet.app.data.animoji

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.backend.Api
import pw.komet.app.data.chats.ChatReactionSettings

data class Animoji(
    val id: Long,
    val emoji: String,
    val iconUrl: String? = null,
    /** The looping animation the picker and the quick row play. */
    val lottieUrl: String? = null,
    /** The one-shot effect played as the reaction is put on a message. */
    val playUrl: String? = null,
)

class ReactionChoices(assets: List<Animoji>) {
    val items = assets.distinctBy { ChatReactionSettings.normalize(it.emoji) }
    val emojis = items.map(Animoji::emoji)
    private val byEmoji = items.associateBy { ChatReactionSettings.normalize(it.emoji) }

    fun find(emoji: String): Animoji? = byEmoji[ChatReactionSettings.normalize(emoji)]

    fun offered(allowed: (String) -> Boolean): Pair<List<String>, List<String>> {
        val all = emojis.filter(allowed)
        return all.take(6) to all
    }
}

class AnimojiRepository(
    private val recentStore: RecentAnimojiStore? = null,
    private val source: AnimojiSource,
    private val authorized: StateFlow<Boolean> = Api.authorized,
) {
    private val loadMutex = Mutex()
    private val reactionMutex = Mutex()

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

    private val _reactions = MutableStateFlow(ReactionChoices(FALLBACK))
    val reactions: StateFlow<ReactionChoices> = _reactions.asStateFlow()
    private var reactionsLoaded = false
    private var loaded = false

    suspend fun ensureLoaded() {
        loadMutex.withLock {
            if (loaded) return
            val fetched = fetch(source::catalog)
            if (fetched.isEmpty()) return
            _animojis.value = fetched
            loaded = true
        }
    }

    suspend fun ensureReactionsLoaded() {
        reactionMutex.withLock {
            if (reactionsLoaded) return
            val fetched = fetch(source::reactions)
            if (fetched.isEmpty()) {
                ensureLoaded()
                _reactions.value = ReactionChoices(animojis.value)
                return
            }
            _reactions.value = ReactionChoices(fetched)
            reactionsLoaded = true
        }
    }

    private suspend fun fetch(request: suspend () -> List<Animoji>): List<Animoji> {
        authorized.first { it }
        return try {
            request()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }

    private companion object {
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
