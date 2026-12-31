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
import kolibri.sdk.VideoFrameInfoHolder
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
private const val MaxVideoSources = 64

internal fun groupVideoLayout(tiles: List<Pair<String, VideoSize>>): Map<String, VideoSize> = buildMap {
    val largestFirst = tiles.sortedByDescending { (_, view) -> view.width.toLong() * view.height }
    for ((author, view) in largestFirst) {
        if (author.isBlank() || author in this) continue
        val capped = VideoSize.forView(view.width, view.height) ?: continue
        put(author, capped)
        if (size == MaxVideoSources) break
    }
}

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
    private val request = MutableStateFlow<Map<String, VideoSize>>(emptyMap())
    val layout: Map<String, VideoSize> get() = request.value
    val receiving = request.map { it.isNotEmpty() }.distinctUntilChanged()

    inner class Tile(
        val author: String,
        private val render: (VideoFrameInfoHolder, ByteArray) -> Boolean,
        inferCamera: Boolean,
        private val onVisible: (Boolean) -> Unit,
    ) {
        var inferCamera = inferCamera
            private set
        @Volatile var view: VideoSize? = null
            private set
        var shown = false
            private set
        var expiresAt = Long.MAX_VALUE
            private set

        fun updateInference(enabled: Boolean) = synchronized(this@GroupVideo) {
            if (inferCamera == enabled) return@synchronized
            inferCamera = enabled
            if (!shown) return@synchronized
            if (enabled) {
                if (clock.now() >= expiresAt) hide()
                else nextExpiry = minOf(nextExpiry, expiresAt)
            }
            updateCameras()
        }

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
            if (hide() && inferCamera) updateCameras()
            updateRequest()
        }

        fun draw(frame: VideoFrameInfoHolder, data: ByteArray, now: Long, epoch: Long): Boolean {
            if (view == null || !render(frame, data)) return false
            synchronized(this@GroupVideo) {
                if (view == null || generation != epoch || author !in layout) return false
                expiresAt = now + CameraTimeoutMillis
                if (inferCamera && expiresAt < nextExpiry) nextExpiry = expiresAt
                if (!shown) {
                    shown = true
                    onVisible(true)
                    if (inferCamera) updateCameras()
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
            for (tile in tiles) if (tile.inferCamera && tile.shown) add(tile.author)
        }
    }

    fun nextLayout(): Map<String, VideoSize>? {
        val now = clock.now()
        if (now >= nextExpiry) synchronized(this) {
            var changed = false
            nextExpiry = Long.MAX_VALUE
            for (tile in tiles) {
                if (!tile.inferCamera || !tile.shown) continue
                if (now >= tile.expiresAt && tile.hide()) changed = true
                if (tile.expiresAt < nextExpiry) nextExpiry = tile.expiresAt
            }
            if (changed) updateCameras()
        }
        return layout.ifEmpty { null }
    }

    private fun updateRequest() {
        request.value = groupVideoLayout(tiles.map { it.author to checkNotNull(it.view) })
        var changed = false
        for (tile in tiles) {
            if (tile.author !in layout && tile.hide() && tile.inferCamera) changed = true
        }
        if (changed) updateCameras()
    }

    fun draw(frame: VideoFrameInfoHolder, data: ByteArray): Boolean {
        val author = frame.author ?: return false
        if (author !in layout) return false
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
                        video.receiveGroup(group::nextLayout, group::draw) { if (!it) group.clearFrames() }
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
    inferCamera: Boolean,
) : TextureView.SurfaceTextureListener {
    private var renderer: PeerRenderer? = null
    private var tile: GroupVideo.Tile? = null
    private var size = IntSize.Zero
    private enum class Picture { Empty, Shown, Hidden }
    private var picture by mutableStateOf(Picture.Empty)
    val visible get() = picture == Picture.Shown
    val hidden get() = picture == Picture.Hidden
    var inferCamera = inferCamera
        set(value) {
            if (field == value) return
            field = value
            tile?.updateInference(value)
        }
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
        val active = tile ?: video.Tile(author, target::draw, inferCamera) {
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
internal fun GroupVideoTile(video: GroupVideo, author: String, screen: Boolean, inferCamera: Boolean): Boolean {
    if (!video.enabled || author.isBlank()) return false
    return key(video, author, screen) {
        val surface = remember { GroupSurface(video, author, inferCamera) }
        val backdrop = if (screen) MaterialTheme.colorScheme.scrim.toArgb() else null
        SideEffect {
            surface.backdrop = backdrop
            surface.inferCamera = inferCamera
        }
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
