package pw.komet.app.frontend.chats.chat.viewer

import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import android.content.Context
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import pw.komet.app.data.media.VideoStreamCache
import kotlin.coroutines.coroutineContext

/**
 * The videos of one open viewer. The original keeps up to five players alive, one per video
 * page; here ONE player follows the current page and every video keeps what the original's
 * `_VideoPlaybackSession` kept for it — its addresses, chosen quality, position and whether it
 * was playing — so swiping back resumes where it stood. Volume and speed belong to the
 * viewer, as the original carries them over between qualities. What was downloaded stays
 * in [VideoStreamCache], so going back to a video does not fetch it again.
 */
@Stable
@OptIn(UnstableApi::class)
class ViewerVideoPlayer(context: Context) {
    private class Session(
        val videoKey: String?,
        var sources: Map<String, String> = emptyMap(),
        var quality: String? = null,
        var positionMs: Long = 0L,
        var playWhenActive: Boolean = true,
    )

    private val engine = lazy(LazyThreadSafetyMode.NONE) { createPlayer(context) }
    private val player by engine
    private val sessions = HashMap<String, Session>()
    private var surface: TextureView? = null

    var activeId by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var firstFrame by mutableStateOf(false)
        private set
    var aspect by mutableFloatStateOf(0f)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var volume by mutableFloatStateOf(1f)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var quality by mutableStateOf<String?>(null)
        private set
    var qualities by mutableStateOf<List<String>>(emptyList())
        private set

    private fun createPlayer(context: Context): ExoPlayer {
        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(VideoStreamCache.mediaSourceFactory(context))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                positionMs = player.currentPosition.coerceAtLeast(0L)
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    loading = false
                    durationMs = player.duration.coerceAtLeast(0L)
                }
                if (state == Player.STATE_ENDED) activeSession()?.playWhenActive = false
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }

            override fun onRenderedFirstFrame() {
                firstFrame = true
            }

            override fun onPlayerError(error: PlaybackException) {
                loading = false
                failed = true
            }
        })
        return player
    }

    /** Makes [item] the playing video, or stops playing when the page is not a video. */
    suspend fun activate(item: ViewerMedia?, sources: suspend (ViewerMedia) -> Map<String, String>) {
        val videoId = item?.takeIf { it.isVideo }?.id
        if (videoId == activeId) return
        park()
        activeId = videoId
        if (item == null || !item.isVideo) return
        resetFor(item)
        val session = sessions.getOrPut(item.id) {
            Session(videoKey = item.videoKey)
        }
        if (session.sources.isEmpty()) {
            loading = true
            session.sources = try {
                sources(item)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyMap()
            }
        }
        if (activeId != item.id) return
        if (session.sources.isEmpty()) {
            loading = false
            failed = true
            return
        }
        val chosen = session.quality?.takeIf { it in session.sources } ?: session.sources.keys.first()
        play(session, chosen)
    }

    fun togglePlay() {
        val session = activeSession() ?: return
        if (player.isPlaying) {
            session.playWhenActive = false
            player.pause()
            return
        }
        session.playWhenActive = true
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
        player.play()
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceAtLeast(0L))
        this.positionMs = positionMs
    }

    fun changeVolume(value: Float) {
        volume = value.coerceIn(0f, 1f)
        player.volume = volume
    }

    fun changeSpeed(value: Float) {
        speed = value
        player.playbackParameters = PlaybackParameters(value)
    }

    fun changeQuality(value: String) {
        val session = activeSession() ?: return
        if (value == quality || value !in session.sources) return
        session.positionMs = player.currentPosition
        session.playWhenActive = player.isPlaying || player.playWhenReady
        play(session, value)
    }

    /** The address and quality [itemId] plays at, once its addresses are known. */
    fun playingSource(itemId: String): Pair<String, String>? {
        val session = sessions[itemId] ?: return null
        val quality = session.quality ?: return null
        val url = session.sources[quality] ?: return null
        return quality to url
    }

    fun attach(view: TextureView) {
        surface = view
        player.setVideoTextureView(view)
    }

    fun detach(view: TextureView) {
        if (surface !== view) return
        surface = null
        player.clearVideoTextureView(view)
    }

    /** Samples the position for the visible seek bar during playback. */
    suspend fun follow() {
        while (coroutineContext.isActive) {
            withFrameMillis { }
            positionMs = player.currentPosition.coerceAtLeast(0L)
        }
    }

    /** The app left the screen: the video stops, and stays stopped until it is played again. */
    fun pauseForBackground() {
        activeSession()?.playWhenActive = false
        if (engine.isInitialized()) player.pause()
    }

    fun release() {
        if (engine.isInitialized()) player.release()
    }

    private fun play(session: Session, chosen: String) {
        val url = session.sources[chosen] ?: return
        session.quality = chosen
        quality = chosen
        qualities = session.sources.keys.toList()
        failed = false
        loading = true
        player.setMediaItem(VideoStreamCache.item(url, session.videoKey, chosen), session.positionMs)
        player.volume = volume
        player.playbackParameters = PlaybackParameters(speed)
        player.playWhenReady = session.playWhenActive
        player.prepare()
    }

    private fun park() {
        if (!engine.isInitialized()) return
        val session = activeSession()
        if (session != null && player.playbackState != Player.STATE_IDLE) {
            session.positionMs = if (player.playbackState == Player.STATE_ENDED) 0L else player.currentPosition
            if (player.playbackState != Player.STATE_ENDED) session.playWhenActive = player.playWhenReady
        }
        player.stop()
        player.clearMediaItems()
    }

    private fun resetFor(item: ViewerMedia) {
        val session = sessions[item.id]
        loading = false
        failed = false
        buffering = false
        firstFrame = false
        aspect = 0f
        positionMs = session?.positionMs ?: 0L
        durationMs = item.media.durationMs
        quality = session?.quality
        qualities = session?.sources?.keys?.toList().orEmpty()
    }

    private fun activeSession(): Session? = activeId?.let(sessions::get)
}
