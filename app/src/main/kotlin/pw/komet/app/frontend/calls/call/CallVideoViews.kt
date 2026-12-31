package pw.komet.app.frontend.calls.call

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.SurfaceRequest
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kolibri.sdk.VideoFrameInfoHolder
import kotlinx.coroutines.CancellationException
import pw.komet.app.R
import pw.komet.app.core.calls.CallManager
import pw.komet.app.core.calls.CallVideo
import pw.komet.app.core.calls.PeerPixels
import pw.komet.app.core.calls.VideoSize
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.safeBars
import kotlin.math.roundToInt

internal class PeerRenderer(private val mirror: Boolean = false) : TextureView.SurfaceTextureListener {
    private val surfaceLock = Any()
    private var surface: Surface? = null
    @Volatile var size: VideoSize? = null
    @Volatile var screenBackdrop: Int? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var pixels: PeerPixels? = null
    private var bitmap: Bitmap? = null

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        synchronized(surfaceLock) {
            surface?.release()
            surface = Surface(texture)
        }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        detach()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    fun detach() = synchronized(surfaceLock) {
        surface?.release()
        surface = null
    }

    fun draw(frame: VideoFrameInfoHolder, data: ByteArray): Boolean =
        draw(frame.width, frame.height, frame.rotation, data)

    internal fun draw(width: Int, height: Int, rotation: Int, data: ByteArray): Boolean {
        val rgb = pixels?.takeIf { it.width == width && it.height == height }
            ?: PeerPixels(width, height).also { pixels = it }
        val image = bitmap?.takeIf { it.width == rgb.columns && it.height == rgb.rows }
            ?: Bitmap.createBitmap(rgb.columns, rgb.rows, Bitmap.Config.ARGB_8888).also { bitmap = it }
        rgb.convert(data)
        image.setPixels(rgb.argb, 0, rgb.columns, 0, 0, rgb.columns, rgb.rows)
        synchronized(surfaceLock) {
            val target = surface?.takeIf { it.isValid } ?: return false
            val canvas = runCatching { target.lockCanvas(null) }.getOrNull() ?: return false
            try {
                val sideways = rotation == 90 || rotation == 270
                val scaleX = canvas.width.toFloat() / (if (sideways) rgb.rows else rgb.columns)
                val scaleY = canvas.height.toFloat() / (if (sideways) rgb.columns else rgb.rows)
                val backdrop = screenBackdrop
                val scale = if (backdrop != null) {
                    canvas.drawColor(backdrop)
                    minOf(scaleX, scaleY)
                } else maxOf(scaleX, scaleY)
                canvas.save()
                canvas.translate(canvas.width / 2f, canvas.height / 2f)
                if (mirror && backdrop == null) canvas.scale(-1f, 1f)
                canvas.rotate(rotation.toFloat())
                canvas.scale(scale, scale)
                canvas.drawBitmap(image, -rgb.columns / 2f, -rgb.rows / 2f, paint)
                canvas.restore()
            } finally {
                target.unlockCanvasAndPost(canvas)
            }
        }
        return true
    }
}

@Composable
internal fun PeerVideo(video: CallVideo, callKey: Long, visible: Boolean, screenSharing: Boolean) {
    val renderer = remember(video) { PeerRenderer() }
    val backdrop = if (screenSharing) MaterialTheme.colorScheme.scrim.toArgb() else null
    SideEffect { renderer.screenBackdrop = backdrop }
    val owner = LocalLifecycleOwner.current
    val notify = LocalShowNotification.current
    val failure = stringResource(R.string.call_video_failed)
    AndroidView(
        factory = { TextureView(it).also { view -> view.surfaceTextureListener = renderer } },
        modifier = Modifier.fillMaxSize()
            .onSizeChanged { renderer.size = VideoSize.forView(it.width, it.height) }
            .graphicsLayer { alpha = if (visible) 1f else 0f },
        onRelease = { view ->
            view.surfaceTextureListener = null
            renderer.detach()
        },
    )
    LaunchedEffect(owner, video) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                video.receive({ renderer.size }, renderer::draw) { visible ->
                    if (CallManager.state.value?.peerFrame != visible) CallManager.setPeerFrame(callKey, visible)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (CallManager.videoFor(callKey) === video) notify(failure)
            }
        }
    }
}

@Composable
internal fun CallPictures(
    name: String,
    avatarUrl: String?,
    camera: Boolean,
    peerVideo: Boolean,
    peerFrame: Boolean,
    preview: SurfaceRequest?,
    swapped: Boolean,
    onSwap: () -> Unit,
    onToggleControls: () -> Unit,
    peer: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var x by rememberSaveable { mutableFloatStateOf(1f) }
    var y by rememberSaveable { mutableFloatStateOf(1f) }
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    val bars = WindowInsets.safeBars
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val margin = with(density) { 12.dp.toPx() }
        val left = bars.getLeft(density, direction) + margin
        val top = bars.getTop(density) + with(density) { 72.dp.toPx() }
        val roomX = (constraints.maxWidth - left - bars.getRight(density, direction) - margin).coerceAtLeast(1f)
        val roomY = (constraints.maxHeight - top - bars.getBottom(density) - with(density) { 128.dp.toPx() }).coerceAtLeast(1f)
        val width = minOf(roomX * 0.32f, roomY * 0.625f, with(density) { 136.dp.toPx() })
        val height = width * 1.6f
        val rangeX = (roomX - width).coerceAtLeast(1f)
        val rangeY = (roomY - height).coerceAtLeast(1f)
        val shape = MaterialTheme.shapes.large
        val tile = Modifier.zIndex(1f)
            .offset { IntOffset((left + x * rangeX).roundToInt(), (top + y * rangeY).roundToInt()) }
            .size(with(density) { width.toDp() }, with(density) { height.toDp() })
            .clip(shape).background(cs.surfaceContainerHigh)
            .border(1.dp, cs.outlineVariant, shape)
            .pointerInput(rangeX, rangeY) {
                detectDragGestures { change, delta ->
                    change.consume()
                    x = (x + delta.x / rangeX).coerceIn(0f, 1f)
                    y = (y + delta.y / rangeY).coerceIn(0f, 1f)
                }
            }
            .clickable(onClickLabel = stringResource(R.string.call_video_swap), onClick = onSwap)
        val full = Modifier.fillMaxSize().clickable(
            interactionSource = null,
            indication = null,
            enabled = camera || peerVideo,
            onClickLabel = stringResource(R.string.call_video_controls),
            onClick = onToggleControls,
        )
        Box(if (swapped) tile else full, contentAlignment = Alignment.Center) {
            peer()
            if ((camera || peerVideo) && !peerFrame) {
                ContactAvatar(name, avatarUrl = avatarUrl, size = if (swapped) 48.dp else 120.dp)
            }
        }
        if (camera) Box(if (swapped) full else tile) {
            if (preview != null) CameraXViewfinder(
                surfaceRequest = preview,
                implementationMode = ImplementationMode.EMBEDDED,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
