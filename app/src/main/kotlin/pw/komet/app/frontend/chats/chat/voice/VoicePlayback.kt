package pw.komet.app.frontend.chats.chat.voice

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pw.komet.app.data.media.VoiceCache
import pw.komet.app.frontend.chats.chat.VoiceAttach

enum class VoiceFailure { Download, Playback }

/**
 * Plays the voice messages of one chat. There is ONE player, so starting a voice pauses the
 * one before it — the original keeps a single active voice for the whole app — and each
 * voice remembers where it was paused, so coming back to it resumes rather than restarts.
 *
 * Voices are played from the local copy [VoiceCache] keeps, never streamed: the button shows
 * a download arrow until the copy exists, exactly as the original's does.
 *
 * Every call is expected on the main thread, where the player lives.
 */
class VoicePlayback(
    private val context: Context,
    private val scope: CoroutineScope,
    private val cache: VoiceCache = VoiceCache(context),
    private val onFailure: (VoiceFailure) -> Unit,
) {
    var activeId by mutableStateOf<Long?>(null)
        private set
    var playing by mutableStateOf(false)
        private set

    /** Where the active voice is, in ms. Only the active bubble reads it, so only it redraws. */
    var activePosition by mutableLongStateOf(0L)
        private set

    private val pausedAt = mutableStateMapOf<Long, Long>()
    private val downloads = mutableStateMapOf<Long, Float>()
    private val downloaded = mutableStateMapOf<Long, Boolean>()

    private var player: ExoPlayer? = null
    private var ticker: Job? = null
    private var scrubbing: Long? = null
    private var resumeAfterScrub = false

    /** A fraction while the copy is being fetched, null otherwise; 0 before the size is known. */
    fun downloadProgress(voice: VoiceAttach): Float? = downloads[voice.audioId]

    /** Read during composition, so it only reads: a cache hit found here is not written back. */
    fun isDownloaded(voice: VoiceAttach): Boolean =
        downloaded[voice.audioId] ?: cache.isCached(voice.audioId)

    fun positionOf(voice: VoiceAttach): Long =
        if (activeId == voice.audioId) activePosition else pausedAt[voice.audioId] ?: 0L

    fun toggle(voice: VoiceAttach) {
        if (activeId == voice.audioId && playing) {
            pause()
            return
        }
        play(voice, from = positionOf(voice).takeIf { it < voice.durationMs - END_EPSILON } ?: 0L)
    }

    fun seek(voice: VoiceAttach, fraction: Float) {
        if (!isDownloaded(voice)) {
            toggle(voice)
            return
        }
        scrubStart(voice)
        scrubTo(voice, fraction)
        scrubEnd()
    }

    /** A drag over the wave: playback holds still while the finger decides where to go. */
    fun scrubStart(voice: VoiceAttach) {
        if (!isDownloaded(voice) || scrubbing != null) return
        scrubbing = voice.audioId
        resumeAfterScrub = activeId == voice.audioId && playing
        if (resumeAfterScrub) pause()
        if (activeId != voice.audioId) takeOver(voice)
    }

    fun scrubTo(voice: VoiceAttach, fraction: Float) {
        if (scrubbing != voice.audioId) return
        activePosition = (fraction.coerceIn(0f, 1f) * voice.durationMs).toLong()
    }

    fun scrubEnd() {
        val id = scrubbing ?: return
        scrubbing = null
        player?.seekTo(activePosition)
        pausedAt[id] = activePosition
        if (resumeAfterScrub) player?.play()
        resumeAfterScrub = false
    }

    fun release() {
        ticker?.cancel()
        player?.release()
        player = null
        playing = false
    }

    /** Fetches the local copy ahead of a tap, as the original's `prefetch`; quiet on failure. */
    fun prefetch(voice: VoiceAttach) {
        if (voice.url == null || isDownloaded(voice)) return
        download(voice, quiet = true)
    }

    /**
     * The voice the latest tap asked for while it was still coming, and where to start it. Only
     * that one starts when its download lands: a tap during a prefetch used to be swallowed, and
     * a slow download that finished late cut off the voice chosen after it.
     */
    private var wanted: Pair<VoiceAttach, Long>? = null

    /** The disk decides, not [downloaded]: the storage trim may have taken the file since. */
    private fun play(voice: VoiceAttach, from: Long) {
        if (cache.isCached(voice.audioId)) {
            wanted = null
            start(voice, from)
            return
        }
        downloaded.remove(voice.audioId)
        if (voice.url == null) {
            onFailure(VoiceFailure.Download)
            return
        }
        wanted = voice to from
        download(voice, quiet = false)
    }

    private fun download(voice: VoiceAttach, quiet: Boolean) {
        val url = voice.url ?: return
        if (voice.audioId in downloads) return
        downloads[voice.audioId] = 0f
        scope.launch {
            val file = cache.fetch(voice.audioId, url) { downloads[voice.audioId] = it }
            downloads.remove(voice.audioId)
            val asked = wanted?.takeIf { it.first.audioId == voice.audioId }
            if (asked != null) wanted = null
            if (file == null) {
                if (!quiet || asked != null) onFailure(VoiceFailure.Download)
                return@launch
            }
            downloaded[voice.audioId] = true
            if (asked != null) start(asked.first, asked.second)
        }
    }

    private fun start(voice: VoiceAttach, from: Long) {
        takeOver(voice)
        val player = player()
        player.seekTo(from)
        activePosition = from
        player.play()
    }

    /** Hands the one player to [voice], parking the previous voice where it stopped. */
    private fun takeOver(voice: VoiceAttach) {
        val previous = activeId
        if (previous == voice.audioId) return
        if (previous != null) pausedAt[previous] = activePosition
        val player = player()
        player.pause()
        player.setMediaItem(cache.item(voice.audioId))
        player.prepare()
        activeId = voice.audioId
        activePosition = pausedAt[voice.audioId] ?: 0L
    }

    private fun pause() {
        player?.pause()
        activeId?.let { pausedAt[it] = activePosition }
    }

    private fun player(): ExoPlayer = player ?: ExoPlayer.Builder(context).setMediaSourceFactory(cache.mediaSourceFactory()).build().also { created ->
        created.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                .build(),
            true,
        )
        created.addListener(listener)
        player = created
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playing = isPlaying
            if (isPlaying) startTicker() else ticker?.cancel()
        }

        /** Played to the end: the next tap starts over, as it does in the original. */
        override fun onPlaybackStateChanged(state: Int) {
            if (state != Player.STATE_ENDED) return
            activeId?.let { pausedAt[it] = 0L }
            activePosition = 0L
            player?.pause()
            player?.seekTo(0L)
        }

        override fun onPlayerError(error: PlaybackException) {
            playing = false
            onFailure(VoiceFailure.Playback)
        }
    }

    /** The player reports no position on its own; a scrub owns the position while it lasts. */
    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                if (scrubbing == null) activePosition = player?.currentPosition ?: activePosition
                delay(TICK_MILLIS)
            }
        }
    }

    private companion object {
        const val TICK_MILLIS = 50L
        const val END_EPSILON = 50L
    }
}
