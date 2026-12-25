package pw.komet.app.frontend.chats.chat.attach.video

import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/**
 * The player behind a video preview: the source plays on a loop over the kept piece, as the
 * original's `_onTick` keeps it — past the end it goes back to the start, and a seek before
 * the start is pulled back to it. [position] is sampled once a frame for the playhead.
 */
@Stable
internal class VideoPreviewPlayer(context: Context, source: Uri) {
    private val player = ExoPlayer.Builder(context).build().apply {
        setMediaItem(MediaItem.fromUri(source))
        playWhenReady = true
        prepare()
    }

    var playing by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(0L)
        private set

    var scrubbing by mutableStateOf(false)
        private set

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }
        })
    }

    val durationMs: Long
        get() = player.duration.takeIf { it > 0L } ?: 0L

    fun attach(view: TextureView) = player.setVideoTextureView(view)

    fun detach(view: TextureView) = player.clearVideoTextureView(view)

    fun setMuted(muted: Boolean) {
        player.volume = if (muted) 0f else 1f
    }

    fun togglePlay(edit: VideoEdit) {
        if (player.isPlaying) {
            player.pause()
            return
        }
        if (edit.endMs > 0L && player.currentPosition >= edit.endMs) player.seekTo(edit.startMs)
        player.play()
    }

    /** While a finger scrubs, the loop is left alone and the player follows the finger. */
    fun scrub(positionMs: Long, active: Boolean) {
        scrubbing = active
        if (active && player.isPlaying) player.pause()
        player.seekTo(positionMs)
        position = positionMs
    }

    fun pause() = player.pause()

    suspend fun follow(startMs: Long, endMs: Long) {
        val trackPlayback = playing
        while (coroutineContext.isActive) {
            if (scrubbing) return
            val now = player.currentPosition
            position = now
            if (endMs > 0L && now >= endMs) {
                player.seekTo(startMs)
                if (!player.isPlaying) player.play()
            } else if (now < startMs - LOOP_SLACK_MS) {
                player.seekTo(startMs)
                position = startMs
            }
            if (!trackPlayback) return
            withFrameMillis { }
        }
    }

    fun release() = player.release()

    private companion object {
        const val LOOP_SLACK_MS = 120L
    }
}
