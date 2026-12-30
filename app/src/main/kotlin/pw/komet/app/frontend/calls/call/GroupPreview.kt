package pw.komet.app.frontend.calls.call

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import pw.komet.app.core.calls.CameraPixels

internal class GroupPreview {
    var stream by mutableStateOf<Stream?>(null)
        private set

    fun start(front: Boolean): (CameraPixels) -> Unit {
        val next = Stream(front)
        stream = next
        return next::draw
    }

    fun stop() {
        stream = null
    }

    class Stream(private val front: Boolean) {
        @Volatile private var targets = emptyList<Target>()

        fun attach(texture: SurfaceTexture, width: Int, height: Int): Target {
            val target = Target(PeerRenderer(mirror = front))
            target.renderer.onSurfaceTextureAvailable(texture, width, height)
            targets = targets + target
            return target
        }

        fun detach(target: Target) {
            targets = targets - target
            target.renderer.detach()
        }

        fun draw(frame: CameraPixels) {
            val current = targets
            for (index in current.indices) {
                val target = current[index]
                val drawn = try {
                    target.renderer.draw(frame.upright.width, frame.upright.height, 0, frame.i420)
                } catch (_: RuntimeException) {
                    false
                }
                if (drawn && !target.visible) target.visible = true
            }
        }
    }

    class Target(val renderer: PeerRenderer) {
        var visible by mutableStateOf(false)
    }
}

@Composable
internal fun GroupPreviewTile(preview: GroupPreview): Boolean {
    val stream = preview.stream ?: return false
    return key(stream) {
        var target by remember { mutableStateOf<GroupPreview.Target?>(null) }
        fun detach() {
            target?.let(stream::detach)
            target = null
        }
        AndroidView(
            factory = { context ->
                TextureView(context).also { view ->
                    view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            detach()
                            target = stream.attach(texture, width, height)
                        }

                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            detach()
                            return true
                        }

                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { view ->
                view.surfaceTextureListener = null
                detach()
            },
        )
        target?.visible == true
    }
}
