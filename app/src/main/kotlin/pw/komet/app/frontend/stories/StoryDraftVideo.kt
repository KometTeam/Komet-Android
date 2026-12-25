package pw.komet.app.frontend.stories

import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer

/** A texture participates in the editor transition and draws underneath draggable link stickers. */
@Composable
internal fun StoryDraftVideo(uri: Uri, playing: Boolean, onReady: (Long) -> Unit, onError: () -> Unit) {
    val context = LocalContext.current
    val player = remember(context, uri) { ExoPlayer.Builder(context).build() }
    val ready by rememberUpdatedState(onReady)
    val failed by rememberUpdatedState(onError)
    var aspect by remember(player) { mutableFloatStateOf(9f / 16f) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && player.duration > 0) ready(player.duration)
            }
            override fun onPlayerError(error: PlaybackException) = failed()
        }
        player.addListener(listener)
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleResumeEffect(player, playing) {
        player.playWhenReady = playing
        onPauseOrDispose { player.playWhenReady = false }
    }
    AndroidView(
        factory = { TextureView(it).also(player::setVideoTextureView) },
        modifier = Modifier.aspectRatio(aspect),
    )
}
