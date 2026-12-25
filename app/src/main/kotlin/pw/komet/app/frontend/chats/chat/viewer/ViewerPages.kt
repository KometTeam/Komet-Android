package pw.komet.app.frontend.chats.chat.viewer

import pw.komet.app.frontend.chats.chat.rememberMediaImage
import android.view.TextureView
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import androidx.compose.ui.composed
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * The zoom of one photo page, 1x to 5x as the original's `InteractiveViewer`. The pan is kept
 * inside the picture, so a zoomed photo cannot be dragged off the screen.
 */
@Stable
class PhotoZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    val zoomed: Boolean get() = scale > ZOOMED

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    /** A double tap zooms in on the point tapped, as Telegram's does, or back out. */
    fun toggle(at: Offset, width: Float, height: Float) {
        val (nextScale, nextOffset) = toggleTarget(at, width, height)
        scale = nextScale
        offset = nextOffset
    }

    /**
     * [toggle] played out over Telegram's 250 ms (`PhotoViewer.animateTo`, decelerating at
     * 1.5); a pinch landing meanwhile takes over from wherever the picture is.
     */
    suspend fun animateToggle(at: Offset, width: Float, height: Float) {
        val fromScale = scale
        val fromOffset = offset
        val (toScale, toOffset) = toggleTarget(at, width, height)
        animate(0f, 1f, animationSpec = tween(TOGGLE_MILLIS, easing = ZoomEase)) { t, _ ->
            scale = fromScale + (toScale - fromScale) * t
            offset = fromOffset + (toOffset - fromOffset) * t
        }
    }

    private fun toggleTarget(at: Offset, width: Float, height: Float): Pair<Float, Offset> {
        if (zoomed) return 1f to Offset.Zero
        return target(DOUBLE_TAP_SCALE / scale, Offset.Zero, at, width, height)
    }

    /**
     * Scales by [zoom] about [centroid] — the point between the fingers stays under them, as in
     * Telegram's `PhotoViewer` — then pans by [pan]. The picture is scaled about the page's
     * centre, so the point at `c` (from the centre) moves to `offset + scale·c`; keeping it put
     * means the offset follows `(offset − c)·zoom + c`. An event with no finger that was down
     * before has no centroid (`Offset.Unspecified`, NaN): it scales about the centre instead, or
     * the NaN sticks in the offset and the picture is never drawn again.
     */
    fun apply(zoom: Float, pan: Offset, centroid: Offset, width: Float, height: Float) {
        val (nextScale, nextOffset) = target(zoom, pan, centroid, width, height)
        scale = nextScale
        offset = nextOffset
    }

    private fun target(zoom: Float, pan: Offset, centroid: Offset, width: Float, height: Float): Pair<Float, Offset> {
        val next = (scale * zoom).coerceIn(1f, MAX_SCALE)
        val factor = next / scale
        val fromCentre = if (centroid.isSpecified) centroid - Offset(width / 2f, height / 2f) else Offset.Zero
        val limitX = width * (next - 1f) / 2f
        val limitY = height * (next - 1f) / 2f
        val moved = (offset - fromCentre) * factor + fromCentre + pan
        return next to Offset(moved.x.coerceIn(-limitX, limitX), moved.y.coerceIn(-limitY, limitY))
    }

    private companion object {
        const val MAX_SCALE = 5f
        const val DOUBLE_TAP_SCALE = 2.5f
        const val ZOOMED = 1.01f
        const val TOGGLE_MILLIS = 250
        val ZoomEase = Easing { 1f - (1f - it) * (1f - it) * (1f - it) }
    }
}

/**
 * Pinch zooms, and a drag pans only once the photo is zoomed: a one-finger drag on an
 * unzoomed photo is left unconsumed, which is what lets the pager behind it turn the page.
 */
private fun Modifier.zoomGestures(zoom: PhotoZoom, scope: CoroutineScope, onTap: () -> Unit): Modifier = composed {
    var animation by remember { mutableStateOf<Job?>(null) }
    pointerInput(zoom) {
        detectTapGestures(
            onTap = { onTap() },
            onDoubleTap = { at ->
                animation?.cancel()
                animation = scope.launch { zoom.animateToggle(at, size.width.toFloat(), size.height.toFloat()) }
            },
        )
    }.pointerInput(zoom) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val event = awaitPointerEvent()
                val fingers = event.changes.count { it.pressed }
                if (fingers > 1 || zoom.zoomed) {
                    animation?.cancel()
                    zoom.apply(
                        event.calculateZoom(),
                        event.calculatePan(),
                        event.calculateCentroid(useCurrent = false),
                        size.width.toFloat(),
                        size.height.toFloat(),
                    )
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

/**
 * Lays [content] out at the size the picture fits at once turned by [turns] quarter turns —
 * the original's `RotatedBox` around the image — and turns it. Without an [aspect] the
 * content fills the turned box and fits itself.
 */
@Composable
internal fun RotatedFit(aspect: Float, turns: Int, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val odd = turns % 2 == 1
        val boxWidth = if (odd) maxHeight else maxWidth
        val boxHeight = if (odd) maxWidth else maxHeight
        val (width, height) = fitted(aspect, boxWidth, boxHeight)
        Box(
            Modifier
                .requiredSize(width, height)
                .graphicsLayer { rotationZ = turns * 90f },
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

private fun fitted(aspect: Float, width: Dp, height: Dp): Pair<Dp, Dp> = when {
    aspect <= 0f || height.value <= 0f -> width to height
    width / height > aspect -> height * aspect to height
    else -> width to width / aspect
}

@Composable
internal fun PhotoPage(item: ViewerMedia, turns: Int, zoom: PhotoZoom, onTap: () -> Unit) {
    val media = item.media
    var loaded by remember(item.id) { mutableStateOf(false) }
    var broken by remember(item.id) { mutableStateOf(false) }
    var intrinsic by remember(item.id) { mutableFloatStateOf(0f) }
    val aspect = if (media.width > 0 && media.height > 0) media.width.toFloat() / media.height else intrinsic
    val tap by rememberUpdatedState(onTap)
    val zoomScope = rememberCoroutineScope()

    Box(
        Modifier
            .fillMaxSize()
            .zoomGestures(zoom, zoomScope) { tap() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x
                    translationY = zoom.offset.y
                },
        ) {
            RotatedFit(aspect, turns) {
                if (media.previewBytes != null && !loaded) {
                    AsyncImage(
                        model = media.previewBytes,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
                if (!media.url.isNullOrEmpty()) {
                    AsyncImage(
                        model = rememberMediaImage(media.url, media),
                        contentDescription = null,
                        onSuccess = { state ->
                            loaded = true
                            val size = state.painter.intrinsicSize
                            if (size.height > 0f) intrinsic = size.width / size.height
                        },
                        onError = { broken = true },
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        }
        when {
            media.url.isNullOrEmpty() && media.previewBytes == null || broken -> BrokenMedia(Symbols.broken_image)
            !loaded -> ViewerSpinner()
        }
    }
}

@Composable
internal fun VideoPage(item: ViewerMedia, turns: Int, player: ViewerVideoPlayer, onTap: () -> Unit) {
    val active = player.activeId == item.id
    val tap by rememberUpdatedState(onTap)
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { tap() } },
        contentAlignment = Alignment.Center,
    ) {
        val media = item.media
        val fallbackAspect = if (media.width > 0 && media.height > 0) media.width.toFloat() / media.height else 0f
        val aspect = if (active && player.aspect > 0f) player.aspect else fallbackAspect
        if (active && player.failed) {
            BrokenMedia(Symbols.error)
            return@Box
        }
        RotatedFit(aspect, turns) {
            if (active) VideoSurface(player)
            if (!active || !player.firstFrame) VideoThumbnail(item)
        }
        if (active && (player.loading || player.buffering)) ViewerSpinner()
    }
}

@Composable
private fun VideoSurface(player: ViewerVideoPlayer) {
    var view by remember { mutableStateOf<TextureView?>(null) }
    AndroidView(
        factory = { context -> TextureView(context).also { view = it } },
        modifier = Modifier.fillMaxSize(),
    )
    DisposableEffect(view) {
        val attached = view
        attached?.let(player::attach)
        onDispose { attached?.let(player::detach) }
    }
}

@Composable
private fun VideoThumbnail(item: ViewerMedia) {
    val media = item.media
    val thumbnail = media.thumbnailUrl
    val model: Any? = if (thumbnail != null) rememberMediaImage(thumbnail, media) else media.previewBytes
    if (model == null) {
        SymbolIcon(Symbols.videocam, color = Color.White.copy(alpha = 0.38f), size = 64.dp)
        return
    }
    AsyncImage(
        model = model,
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun BrokenMedia(icon: Int) {
    SymbolIcon(icon, color = Color.White.copy(alpha = 0.54f), size = 64.dp)
}

@Composable
internal fun ViewerSpinner(size: Dp = 36.dp) {
    CircularProgressIndicator(
        modifier = Modifier.size(size),
        color = Color.White,
        strokeWidth = 2.5.dp,
    )
}
