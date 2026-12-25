package pw.komet.app.frontend.chats.chat.note

import pw.komet.app.core.coroutines.LoggedFailures
import android.content.Context
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import pw.komet.app.data.media.VideoSources
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import pw.komet.app.data.media.VideoNoteCache
import pw.komet.app.frontend.chats.chat.MediaAttach
import java.io.File

/**
 * Plays round notes, inside their bubbles: the original's `VideoNoteBubble` and the note half
 * of its `MediaPlayback`. ONE player for the whole app ([shared]), so starting a note stops
 * the one before it — the original keeps a single playing note — the voice player gives way
 * on its own, since both hold audio focus, and a note goes on playing after its chat is left.
 * While no bubble shows its picture — the chat was left, or the bubble scrolled away — it is
 * drawn by [FloatingVideoNote] instead ([hasBubble]); the app going to the background pauses it.
 *
 * A note plays whole from the local copy [VideoNoteCache] keeps, once: at its end it stops,
 * the bubble shrinks back and a floating circle goes (deviation, Telegram's — the original
 * loops it until another is played). One no longer than [AUTO_LOAD_MILLIS] is fetched ahead as its bubble appears, at
 * most [PRELOADS] at a time, and a tapped one is fetched at once. Two requests for the same
 * note wait for each other instead of writing the same file twice.
 *
 * Deviation: the original keeps up to four paused notes decoded so their last frames stay on
 * screen; here only the current note has a live picture, the others show their posters.
 *
 * Every call is expected on the main thread, where the player lives.
 */
/** Whose note plays, and when it was sent: what the playback pill names and opens. */
data class NoteTrack(val chatId: Long, val messageId: String, val senderId: Long, val time: Long)

class VideoNotePlayback(
    private val context: Context,
    private val scope: CoroutineScope,
    private val source: suspend (chatId: Long, messageId: String, note: MediaAttach) -> String?,
    private val cache: VideoNoteCache = VideoNoteCache(context),
) {
    var activeId by mutableStateOf<Long?>(null)
        private set

    /** The chat the active note belongs to. */
    var activeChatId by mutableStateOf<Long?>(null)
        private set

    /** Some bubble of the active note is on screen and shows its picture. */
    var hasBubble by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set

    /** The active note is decoded and can be sought. */
    var ready by mutableStateOf(false)
        private set
    var scrubbing by mutableStateOf(false)
        private set

    /** 0..1 through the active note; only the active bubble reads it, so only it redraws. */
    var progress by mutableFloatStateOf(0f)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var videoSize by mutableStateOf(IntSize.Zero)
        private set

    /** The message of the active note, for the playback pill. */
    var track by mutableStateOf<NoteTrack?>(null)
        private set

    /** 1, 1.5 or 2, the original's `videoNoteSpeed`; kept from note to note. */
    var speed by mutableFloatStateOf(1f)
        private set

    private val pending = HashMap<Long, NoteTrack>()

    private val loading = mutableStateMapOf<Long, Boolean>()
    private val failed = mutableStateMapOf<Long, Boolean>()
    private val fetching = HashMap<Long, Mutex>()
    private val preloads = Semaphore(PRELOADS)
    private val surfaces = ArrayList<TextureView>()
    private var floating: TextureView? = null
    private var player: ExoPlayer? = null
    private var ticker: Job? = null
    private var resumeAfterScrub = false

    fun isLoading(note: MediaAttach): Boolean = loading[note.videoId] == true

    fun isFailed(note: MediaAttach): Boolean = failed[note.videoId] == true

    fun toggle(chatId: Long, messageId: String, note: MediaAttach, senderId: Long = 0L, time: Long = 0L) {
        val id = note.videoId
        if (id == 0L || note.videoToken == null) return
        pending[id] = NoteTrack(chatId, messageId, senderId, time)
        if (activeId == id) {
            if (ready) {
                if (playing) player?.pause() else player?.play()
            }
            return
        }
        if (loading[id] == true) return
        loading[id] = true
        failed.remove(id)
        scope.launch {
            val file = fetch(chatId, messageId, note)
            loading.remove(id)
            if (file == null) {
                failed[id] = true
                return@launch
            }
            start(chatId, id)
        }
    }

    /** Fetches a short note ahead of a tap; cancelled when its bubble leaves the screen. */
    suspend fun preload(chatId: Long, messageId: String, note: MediaAttach) {
        if (note.videoId == 0L || note.videoToken == null) return
        if (note.durationMs <= 0 || note.durationMs > AUTO_LOAD_MILLIS || cache.isCached(note.videoId)) return
        preloads.withPermit { fetch(chatId, messageId, note) }
    }

    fun isCached(note: MediaAttach): Boolean = note.videoId != 0L && cache.isCached(note.videoId)

    /** The note's local copy as a player source, fetched first when there is none. */
    @OptIn(UnstableApi::class)
    suspend fun localSource(chatId: Long, messageId: String, note: MediaAttach): MediaSource? {
        if (note.videoId == 0L || note.videoToken == null) return null
        fetch(chatId, messageId, note) ?: return null
        return cache.mediaSourceFactory().createMediaSource(cache.item(note.videoId))
    }

    fun seek(fraction: Float) {
        val active = player ?: return
        if (!ready || durationMs <= 0) return
        progress = fraction.coerceIn(0f, 1f)
        active.seekTo((progress * durationMs).toLong())
    }

    /** A drag on the ring: playback holds still while the finger decides where to go. */
    fun scrubStart(fraction: Float) {
        val active = player ?: return
        if (!ready) return
        resumeAfterScrub = playing
        if (playing) active.pause()
        scrubbing = true
        seek(fraction)
    }

    fun scrubTo(fraction: Float) {
        if (scrubbing) seek(fraction)
    }

    fun scrubEnd() {
        if (!scrubbing) return
        scrubbing = false
        if (resumeAfterScrub) player?.play()
        resumeAfterScrub = false
    }

    /** The newest bubble surface shows the picture; when it goes, the one before it takes over. */
    fun attach(view: TextureView) {
        surfaces.remove(view)
        surfaces += view
        hasBubble = true
        player?.setVideoTextureView(view)
    }

    fun detach(view: TextureView) {
        val wasShowing = surfaces.lastOrNull() === view
        surfaces.remove(view)
        hasBubble = surfaces.isNotEmpty()
        if (!wasShowing) return
        val next = surfaces.lastOrNull() ?: floating
        if (next != null) player?.setVideoTextureView(next) else player?.clearVideoTextureView(view)
    }

    /** The floating circle's surface: shows the picture only while no bubble does. */
    fun attachFloating(view: TextureView) {
        floating = view
        if (surfaces.isEmpty()) player?.setVideoTextureView(view)
    }

    fun detachFloating(view: TextureView) {
        if (floating !== view) return
        floating = null
        if (surfaces.isEmpty()) player?.clearVideoTextureView(view)
    }

    fun playPause() {
        val active = player ?: return
        if (!ready) return
        if (playing) active.pause() else active.play()
    }

    fun pause() {
        player?.pause()
    }

    fun cycleSpeed() {
        speed = SPEEDS[(SPEEDS.indexOf(speed) + 1).mod(SPEEDS.size)]
        player?.setPlaybackSpeed(speed)
    }

    /** Stops the active note and lets its floating circle go. */
    fun stop() {
        ticker?.cancel()
        player?.stop()
        player?.clearMediaItems()
        activeId = null
        activeChatId = null
        track = null
        playing = false
        ready = false
        progress = 0f
    }

    fun release() {
        ticker?.cancel()
        player?.release()
        player = null
        playing = false
        activeId = null
        activeChatId = null
        track = null
        ready = false
    }

    private suspend fun fetch(chatId: Long, messageId: String, note: MediaAttach): File? {
        val lock = fetching.getOrPut(note.videoId) { Mutex() }
        return lock.withLock {
            if (cache.isCached(note.videoId)) return@withLock cache.file(note.videoId)
            val url = source(chatId, messageId, note) ?: return@withLock null
            cache.fetch(note.videoId, url)
        }
    }

    private fun start(chatId: Long, id: Long) {
        val active = player()
        active.setMediaItem(cache.item(id))
        active.repeatMode = Player.REPEAT_MODE_OFF
        active.prepare()
        activeId = id
        activeChatId = chatId
        track = pending.remove(id) ?: NoteTrack(chatId, "", 0L, 0L)
        active.setPlaybackSpeed(speed)
        ready = false
        progress = 0f
        durationMs = 0L
        videoSize = IntSize.Zero
        (surfaces.lastOrNull() ?: floating)?.let(active::setVideoTextureView)
        active.play()
    }

    private fun player(): ExoPlayer = player ?: ExoPlayer.Builder(context).setMediaSourceFactory(cache.mediaSourceFactory()).build().also { created ->
        created.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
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

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                stop()
                return
            }
            if (playbackState != Player.STATE_READY) return
            ready = true
            durationMs = player?.duration?.takeIf { it > 0 } ?: 0L
        }

        override fun onVideoSizeChanged(size: VideoSize) {
            videoSize = IntSize(size.width, size.height)
        }

        override fun onPlayerError(error: PlaybackException) {
            activeId?.let { failed[it] = true }
            activeId = null
            track = null
            ready = false
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val active = player ?: break
                if (!scrubbing && durationMs > 0) {
                    progress = (active.currentPosition.toFloat() / durationMs).coerceIn(0f, 1f)
                }
                delay(TICK_MILLIS)
            }
        }
    }

    companion object {
        @Volatile
        private var instance: VideoNotePlayback? = null

        /**
         * The one note player of the app, on the main thread, pausing whenever the app leaves the
         * screen. Its address comes from VIDEO_PLAY (83), the best MP4 only — a note is fetched
         * whole and played from disk, which a stream playlist cannot be.
         */
        fun shared(context: Context): VideoNotePlayback = instance ?: synchronized(this) {
            instance ?: VideoNotePlayback(
                context.applicationContext,
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + LoggedFailures),
                source = { chatId, messageId, note ->
                    VideoSources.fetch(chatId, messageId, note.videoId, note.videoToken).entries
                        .firstOrNull { it.key != VideoSources.AUTO && it.key != VideoSources.EXTERNAL }
                        ?.value
                },
            ).also { created ->
                instance = created
                ProcessLifecycleOwner.get().lifecycle.addObserver(
                    LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) created.pause() },
                )
            }
        }

        /** The original fetches notes of up to 30 s by itself, and no more than two at once. */
        const val AUTO_LOAD_MILLIS = 30_000L
        private val SPEEDS = listOf(1f, 1.5f, 2f)
        private const val PRELOADS = 2
        private const val TICK_MILLIS = 50L
    }
}
