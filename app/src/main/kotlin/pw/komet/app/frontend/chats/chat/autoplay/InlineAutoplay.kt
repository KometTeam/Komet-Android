package pw.komet.app.frontend.chats.chat.autoplay

import android.content.Context
import android.graphics.Matrix
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pw.komet.app.core.config.ChatPreferences
import pw.komet.app.data.media.VideoStreamCache
import pw.komet.app.frontend.chats.chat.MediaAttach
import pw.komet.app.frontend.chats.chat.MediaKind
import pw.komet.app.frontend.chats.chat.note.VideoNotePlayback
import pw.komet.app.frontend.widgets.LocalScreenHidden

/** What a tile can play by itself, muted and looping; [key] names the clip, not the tile. */
sealed class AutoplayClip {
    abstract val key: String
    abstract val setting: ChatPreferences.Flag

    data class Video(val messageId: String, val media: MediaAttach) : AutoplayClip() {
        override val key = clipKey("video", messageId, media)
        override val setting get() = ChatPreferences.Flag.AUTOPLAY_VIDEO
    }

    data class Gif(val url: String, val photoKey: String) : AutoplayClip() {
        override val key get() = "gif:$photoKey"
        override val setting get() = ChatPreferences.Flag.AUTOPLAY_GIF
    }

    data class Note(val messageId: String, val note: MediaAttach) : AutoplayClip() {
        override val key = clipKey("note", messageId, note)
        override val setting get() = ChatPreferences.Flag.AUTOPLAY_VIDEO_NOTE
    }

    companion object {
        private fun clipKey(kind: String, messageId: String, media: MediaAttach): String {
            val base = "$kind:${media.videoId}"
            return media.commentPostId?.let { "$base:$it:$messageId" } ?: base
        }

        /** The original's limit: longer videos wait for a tap. */
        const val MAX_VIDEO_MILLIS = 60_000L

        /** The clip a photo or video tile plays, or null when it plays nothing by itself. */
        fun of(messageId: String, media: MediaAttach): AutoplayClip? = when {
            media.kind == MediaKind.PHOTO -> media.gifUrl?.let { url -> Gif(url, media.identity ?: url) }
            media.isNote -> null
            !media.canResolveVideo -> null
            media.durationMs <= 0 || media.durationMs > MAX_VIDEO_MILLIS -> null
            else -> Video(messageId, media)
        }
    }
}

val LocalInlineAutoplay = staticCompositionLocalOf<InlineAutoplay?> { null }

@Composable
internal fun rememberInlineAutoplay(chatId: Long, notes: VideoNotePlayback, suspended: Boolean): InlineAutoplay {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val autoplay = remember(context, scope, chatId, notes) { InlineAutoplay(context, scope, notes, chatId) }
    DisposableEffect(autoplay) { onDispose { autoplay.release() } }
    SideEffect { autoplay.suspended = suspended }
    return autoplay
}

/**
 * The muted clips of one chat, the original's `MediaAutoplay` and the muted half of its
 * `VideoNoteBubble`: a video of up to a minute, a GIF and a round note play by themselves,
 * looping and silent, while at least [VISIBLE_FRACTION] of the tile is in view, the screen is
 * started and on top, and the viewer is not open over it ([suspended]).
 *
 * At most [MAX_LIVE] players live at once; the one used longest ago — preferably one out of
 * view — gives its player back, and its tile falls back to the picture. A paused clip keeps
 * its player, and its last frame, until then.
 *
 * Deviations: videos and GIFs stream through [VideoStreamCache] (the viewer's own cache, under
 * the same key for a video, so what the tile played the viewer does not fetch again) instead
 * of being downloaded whole first; their sound is not decoded at all. A note plays from the
 * local copy [VideoNotePlayback] keeps, the one its tap plays with sound.
 *
 * Every call is expected on the main thread, where the players live.
 */
@OptIn(UnstableApi::class)
class InlineAutoplay(
    private val context: Context,
    private val scope: CoroutineScope,
    private val notes: VideoNotePlayback,
    private val chatId: Long,
) {
    var suspended by mutableStateOf(false)

    private val handles = HashMap<String, Handle>()
    private val live = ArrayList<Handle>()

    internal fun acquire(clip: AutoplayClip): Handle =
        handles.getOrPut(clip.key) { Handle(clip) }.also { it.refs++ }

    internal fun release(handle: Handle) {
        handle.refs--
        if (handle.refs > 0) return
        handle.close()
        handles.remove(handle.clip.key)
    }

    fun release() {
        handles.values.forEach { it.close() }
        handles.clear()
        live.clear()
    }

    private suspend fun open(clip: AutoplayClip): MediaSource? = when (clip) {
        is AutoplayClip.Video -> {
            val sources = clip.media.videoSources(chatId, clip.messageId)
            PREVIEW_QUALITIES.firstNotNullOfOrNull { quality -> sources[quality]?.let { quality to it } }
                ?.let { (quality, url) ->
                    val key = clip.media.identity ?: clip.media.videoId.toString()
                    VideoStreamCache.mediaSourceFactory(context).createMediaSource(VideoStreamCache.item(url, key, quality))
                }
        }
        is AutoplayClip.Gif -> VideoStreamCache.mediaSourceFactory(context)
            .createMediaSource(VideoStreamCache.keyedItem(clip.url, clip.key))
        is AutoplayClip.Note -> notes.localSource(chatId, clip.messageId, clip.note)
    }

    private fun touch(handle: Handle) {
        live.remove(handle)
        live += handle
        while (live.size > MAX_LIVE) {
            val evicted = live.firstOrNull { it !== handle && !it.wanted } ?: live.first { it !== handle }
            evicted.close()
        }
    }

    internal inner class Handle(val clip: AutoplayClip) {
        var refs = 0
        var hasPlayer by mutableStateOf(false)
            private set
        var hasFrame by mutableStateOf(false)
            private set
        var playing by mutableStateOf(false)
            private set
        var failed by mutableStateOf(false)
            private set
        var videoSize by mutableStateOf(IntSize.Zero)
            private set

        private val owners = HashSet<Any>()
        private val surfaces = ArrayList<TextureView>()
        private var player: ExoPlayer? = null
        private var opening: Job? = null

        val wanted: Boolean get() = owners.isNotEmpty()

        fun want(owner: Any, on: Boolean) {
            if (on) owners += owner else owners -= owner
            sync()
        }

        fun attach(view: TextureView) {
            surfaces.remove(view)
            surfaces += view
            player?.setVideoTextureView(view)
        }

        fun detach(view: TextureView) {
            val wasShowing = surfaces.lastOrNull() === view
            surfaces.remove(view)
            if (!wasShowing) return
            val next = surfaces.lastOrNull()
            if (next != null) player?.setVideoTextureView(next) else player?.clearVideoTextureView(view)
        }

        fun close() {
            opening?.cancel()
            opening = null
            player?.release()
            player = null
            hasPlayer = false
            hasFrame = false
            playing = false
            live.remove(this)
        }

        private fun sync() {
            val active = player
            if (!wanted) {
                active?.pause()
                return
            }
            if (active != null) {
                touch(this)
                active.play()
                return
            }
            if (opening != null || failed) return
            opening = scope.launch {
                val source = try {
                    open(clip)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    null
                }
                opening = null
                if (source == null) {
                    failed = true
                    return@launch
                }
                if (!wanted || refs <= 0) return@launch
                start(source)
            }
        }

        private fun start(source: MediaSource) {
            val created = ExoPlayer.Builder(context).build()
            created.trackSelectionParameters = created.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
            created.volume = 0f
            created.repeatMode = Player.REPEAT_MODE_ONE
            created.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    hasFrame = true
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playing = isPlaying
                }

                override fun onVideoSizeChanged(size: VideoSize) {
                    videoSize = IntSize(size.width, size.height)
                }

                override fun onPlayerError(error: PlaybackException) {
                    failed = true
                    close()
                }
            })
            created.setMediaSource(source)
            created.prepare()
            surfaces.lastOrNull()?.let(created::setVideoTextureView)
            player = created
            hasPlayer = true
            touch(this)
            sync()
        }
    }

    companion object {
        const val MAX_LIVE = 4
        const val VISIBLE_FRACTION = 0.6f
        private const val FADE_MILLIS = 180

        /** The original's order: small enough to start at once, sharp enough for a tile. */
        private val PREVIEW_QUALITIES = listOf("480p", "360p", "720p", "240p", "144p", "1080p")

        @Composable
        internal fun fadeIn(shown: Boolean) =
            animateFloatAsState(if (shown) 1f else 0f, tween(FADE_MILLIS), label = "autoplayFade")
    }
}

/**
 * The moving picture of [clip] over a tile, cropped to fill it, fading in on the first frame;
 * nothing at all while the clip does not play. [enabled] is everything the tile knows (the
 * setting, auto-download, a send in progress); visibility, the screen and the viewer are
 * checked here. Answers whether the clip is moving, so the tile can put its play badge away.
 */
@Composable
fun AutoplaySurface(clip: AutoplayClip?, enabled: Boolean, modifier: Modifier = Modifier): Boolean {
    val autoplay = LocalInlineAutoplay.current
    if (autoplay == null || clip == null) return false
    val handle = remember(autoplay, clip.key) { autoplay.acquire(clip) }
    DisposableEffect(handle) { onDispose { autoplay.release(handle) } }
    var visible by remember { mutableStateOf(false) }
    val hidden = LocalScreenHidden.current.value
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val setting = ChatPreferences[clip.setting]
    val active = enabled && setting && visible && !hidden && !autoplay.suspended &&
        lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val owner = remember { Any() }
    DisposableEffect(handle, active) {
        handle.want(owner, active)
        onDispose { handle.want(owner, false) }
    }
    val alpha by InlineAutoplay.fadeIn(handle.hasFrame && setting && enabled)
    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                val area = coordinates.size.width.toFloat() * coordinates.size.height
                val shown = coordinates.boundsInRoot()
                visible = area > 0f && shown.width * shown.height >= area * InlineAutoplay.VISIBLE_FRACTION
            },
    ) {
        if (handle.hasPlayer && setting && enabled) {
            val video by rememberUpdatedState(handle.videoSize)
            AndroidView(
                factory = { context ->
                    TextureView(context).also { view ->
                        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                            view.setTransform(coverTransform(view.width, view.height, video))
                        }
                        handle.attach(view)
                    }
                },
                update = { view -> view.setTransform(coverTransform(view.width, view.height, video)) },
                onRelease = handle::detach,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    this.alpha = alpha
                    this.clip = true
                },
            )
        }
    }
    return handle.hasFrame && handle.playing && setting && enabled
}

/** Crops a video stretched over the view back to its own shape, filling the view: `BoxFit.cover`. */
internal fun coverTransform(width: Int, height: Int, video: IntSize): Matrix {
    val matrix = Matrix()
    if (width <= 0 || height <= 0 || video.width <= 0 || video.height <= 0) return matrix
    val viewAspect = width.toFloat() / height
    val videoAspect = video.width.toFloat() / video.height
    if (videoAspect > viewAspect) {
        matrix.setScale(videoAspect / viewAspect, 1f, width / 2f, height / 2f)
    } else {
        matrix.setScale(1f, viewAspect / videoAspect, width / 2f, height / 2f)
    }
    return matrix
}
