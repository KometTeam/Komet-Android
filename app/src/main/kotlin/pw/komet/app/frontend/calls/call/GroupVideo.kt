package pw.komet.app.frontend.calls.call

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kolibri.sdk.VideoFrameInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.calls.CallManager
import pw.komet.app.core.calls.CallVideo
import pw.komet.app.core.calls.VideoSize
import pw.komet.app.frontend.widgets.LocalShowNotification

private const val CameraTimeoutMillis = 3_000L

internal class GroupVideo(
    val enabled: Boolean = true,
    private val clock: Clock = Clock { System.nanoTime() / 1_000_000L },
) {
    fun interface Clock {
        fun now(): Long
    }

    @Volatile private var tiles = emptyArray<Tile>()
    @Volatile private var nextExpiry = Long.MAX_VALUE
    @Volatile private var generation = 0L
    private val cameras = MutableStateFlow<Set<String>>(emptySet())
    val activeCameras = cameras.asStateFlow()
    private val request = MutableStateFlow<VideoSize?>(null)
    val size: VideoSize? get() = request.value
    val receiving = request.map { it != null }.distinctUntilChanged()

    inner class Tile(
        val author: String,
        private val render: (VideoFrameInfo, ByteArray) -> Boolean,
        val screen: Boolean = false,
        private val onVisible: (Boolean) -> Unit,
    ) {
        @Volatile var view: VideoSize? = null
            private set
        var shown = false
            private set
        var expiresAt = Long.MAX_VALUE
            private set

        fun resize(width: Int, height: Int) = synchronized(this@GroupVideo) {
            if (!enabled || author.isBlank() || width <= 0 || height <= 0) {
                detach()
                return@synchronized
            }
            val attach = view == null
            view = VideoSize(width, height)
            if (attach) tiles += this
            updateRequest()
        }

        fun detach() = synchronized(this@GroupVideo) {
            if (view == null) return@synchronized
            view = null
            tiles = tiles.filterNot { it === this }.toTypedArray()
            if (hide() && !screen) updateCameras()
            updateRequest()
        }

        fun draw(frame: VideoFrameInfo, data: ByteArray, now: Long, epoch: Long): Boolean {
            if (view == null || !render(frame, data)) return false
            synchronized(this@GroupVideo) {
                if (view == null || generation != epoch) return false
                if (!screen) {
                    expiresAt = now + CameraTimeoutMillis
                    if (expiresAt < nextExpiry) nextExpiry = expiresAt
                }
                if (!shown) {
                    shown = true
                    onVisible(true)
                    if (!screen) updateCameras()
                }
            }
            return true
        }

        fun hide(): Boolean {
            if (!shown) return false
            shown = false
            expiresAt = Long.MAX_VALUE
            onVisible(false)
            return true
        }
    }

    private fun updateCameras() {
        cameras.value = buildSet {
            for (tile in tiles) if (!tile.screen && tile.shown) add(tile.author)
        }
    }

    fun nextSize(): VideoSize? {
        val now = clock.now()
        if (now >= nextExpiry) synchronized(this) {
            var changed = false
            nextExpiry = Long.MAX_VALUE
            for (tile in tiles) {
                if (tile.screen || !tile.shown) continue
                if (now >= tile.expiresAt && tile.hide()) changed = true
                if (tile.expiresAt < nextExpiry) nextExpiry = tile.expiresAt
            }
            if (changed) updateCameras()
        }
        return size
    }

    private fun updateRequest() {
        val largest = tiles.maxByOrNull {
            val view = checkNotNull(it.view)
            view.width.toLong() * view.height
        }?.view
        request.value = largest?.let { VideoSize.forView(it.width, it.height) }
    }

    fun draw(frame: VideoFrameInfo, data: ByteArray): Boolean {
        val author = frame.author ?: return false
        val epoch = generation
        val now = clock.now()
        var drawn = false
        for (tile in tiles) {
            if (tile.author == author && tile.draw(frame, data, now, epoch)) drawn = true
        }
        return drawn
    }

    @Synchronized
    fun clearFrames() {
        generation++
        for (tile in tiles) tile.hide()
        nextExpiry = Long.MAX_VALUE
        cameras.value = emptySet()
    }
}

@Composable
internal fun rememberGroupVideo(video: CallVideo?, callKey: Long): GroupVideo {
    val owner = LocalLifecycleOwner.current
    val group = remember(owner, video, callKey) { GroupVideo(enabled = video != null) }
    if (video != null) {
        val notify by rememberUpdatedState(LocalShowNotification.current)
        val failure by rememberUpdatedState(stringResource(R.string.call_video_failed))
        LaunchedEffect(group) {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    var published = emptySet<String>()
                    try {
                        group.activeCameras.collect { active ->
                            if (published != active && CallManager.videoFor(callKey) === video) {
                                CallManager.setGroupCameras(callKey, active)
                                published = active
                            }
                        }
                    } finally {
                        if (published.isNotEmpty() && CallManager.videoFor(callKey) === video) {
                            CallManager.setGroupCameras(callKey, emptySet())
                        }
                    }
                }
                group.receiving.collectLatest { receiving ->
                    if (!receiving || CallManager.videoFor(callKey) !== video) return@collectLatest
                    try {
                        video.receive(group::nextSize, group::draw) { if (!it) group.clearFrames() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        if (CallManager.videoFor(callKey) === video) notify(failure)
                    }
                }
            }
        }
    }
    return group
}

private class GroupSurface(
    private val video: GroupVideo,
    private val author: String,
    private val screen: Boolean,
) : TextureView.SurfaceTextureListener {
    private var renderer: PeerRenderer? = null
    private var tile: GroupVideo.Tile? = null
    private var size = IntSize.Zero
    private enum class Picture { Empty, Shown, Hidden }
    private var picture by mutableStateOf(Picture.Empty)
    val visible get() = picture == Picture.Shown
    val hidden get() = picture == Picture.Hidden
    var backdrop: Int? = null
        set(value) {
            field = value
            renderer?.screenBackdrop = value
        }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        detach()
        val target = PeerRenderer()
        target.screenBackdrop = backdrop
        target.onSurfaceTextureAvailable(texture, width, height)
        renderer = target
        updateTile()
    }

    fun place(view: IntSize) {
        if (view == size) return
        size = view
        updateTile()
    }

    private fun updateTile() {
        val target = renderer ?: return
        if (size == IntSize.Zero) {
            tile?.detach()
            tile = null
            return
        }
        val active = tile ?: video.Tile(author, target::draw, screen) {
            picture = if (it) Picture.Shown else Picture.Hidden
        }.also { tile = it }
        active.resize(size.width, size.height)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        detach()
        return true
    }

    fun detach() {
        tile?.detach()
        tile = null
        renderer?.detach()
        renderer = null
        picture = Picture.Empty
    }
}

@Composable
internal fun GroupVideoTile(video: GroupVideo, author: String, screen: Boolean): Boolean {
    if (!video.enabled || author.isBlank()) return false
    return key(video, author, screen) {
        val surface = remember { GroupSurface(video, author, screen) }
        val backdrop = if (screen) MaterialTheme.colorScheme.scrim.toArgb() else null
        SideEffect { surface.backdrop = backdrop }
        AndroidView(
            factory = { context ->
                TextureView(context).apply {
                    isOpaque = false
                    surfaceTextureListener = surface
                }
            },
            modifier = Modifier.fillMaxSize()
                .onGloballyPositioned {
                    surface.place(if (it.boundsInWindow().isEmpty) IntSize.Zero else it.size)
                }
                .graphicsLayer { alpha = if (surface.hidden) 0f else 1f },
            onRelease = { view ->
                view.surfaceTextureListener = null
                surface.detach()
            },
        )
        surface.visible
    }
}
