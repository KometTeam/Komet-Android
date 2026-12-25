package pw.komet.app.frontend.chats.chat.viewer

import pw.komet.app.frontend.widgets.TraceOverlay
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import androidx.compose.ui.platform.LocalContext
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.launch
import pw.komet.app.frontend.widgets.LocalScreenNavigator

/**
 * The fullscreen viewer, a port of the original's `PhotoViewerScreen`: the tapped media first,
 * then every photo and video of the chat as the feed is read, newest on the right. It opens out
 * of the tapped tile and closes back into it while the page is still the one that was opened,
 * unturned and unzoomed — as the original's hero is enabled only then; otherwise it fades.
 */
@Composable
fun MediaViewerOverlay(
    request: MediaViewerRequest,
    source: MediaViewerSource,
    onClose: () -> Unit,
    actions: MediaViewerActions = MediaViewerActions(),
    backdrop: ViewerBackdrop? = null,
) {
    TraceOverlay("MediaViewer")
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(request) { MediaViewerState(request, source) }
    val player = remember { ViewerVideoPlayer(context) }
    val zooms = remember { HashMap<String, PhotoZoom>() }
    val haze = remember { HazeState() }
    val saver = rememberViewerSaver(state, player)
    fun zoomOf(id: String): PhotoZoom = zooms.getOrPut(id) { PhotoZoom() }

    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    var morphBack by remember { mutableStateOf(true) }
    var dragY by remember { mutableFloatStateOf(0f) }

    fun close() {
        if (closing) return
        val item = state.current
        morphBack = request.origin != null && item?.id == state.initialId &&
            state.turnsOf(item.id) == 0 && !zoomOf(item.id).zoomed
        closing = true
        scope.launch {
            progress.animateTo(0f, tween(CLOSE_MILLIS, easing = FastOutSlowInEasing))
            onClose()
        }
    }

    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pauseForBackground() }
    val navigator = LocalScreenNavigator.current
    DisposableEffect(navigator) {
        val release = navigator?.holdSwipe()
        onDispose { release?.invoke() }
    }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(OPEN_MILLIS, easing = FastOutSlowInEasing)) }
    LaunchedEffect(state) { state.loadFeed() }
    BackHandler { close() }

    val currentId = state.current?.id
    LaunchedEffect(currentId) {
        val item = state.current
        zooms.forEach { (id, zoom) -> if (id != currentId) zoom.reset() }
        scope.launch { player.activate(item, state::videoSources) }
        if (state.wantsMore) scope.launch { state.loadMore() }
        if (item != null) state.resolveCaption(item)
    }

    val pager = remember(state.pagerGeneration) {
        PagerState(currentPage = state.index) { state.items.size }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect(state::onPageShown)
    }

    val chromeAlpha by animateFloatAsState(
        targetValue = if (state.chromeVisible) 1f else 0f,
        animationSpec = tween(CHROME_MILLIS, easing = EaseOut),
        label = "chrome",
    )
    val chromeShown by remember { derivedStateOf { chromeAlpha > 0f } }
    var viewerWidth by remember { mutableFloatStateOf(1f) }
    var viewerHeight by remember { mutableFloatStateOf(1f) }
    DisposableEffect(backdrop) {
        backdrop?.depth = {
            val pulled = (abs(dragY) / (viewerHeight / 2f).coerceAtLeast(1f)).coerceIn(0f, 1f)
            progress.value * (1f - pulled)
        }
        onDispose { backdrop?.depth = { 0f } }
    }
    val settled by remember { derivedStateOf { progress.value == 1f && !closing } }
    val currentZoom = currentId?.let { zoomOf(it) }
    val zoomed by remember(currentZoom) { derivedStateOf { currentZoom?.zoomed == true } }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged {
                viewerWidth = it.width.toFloat()
                viewerHeight = it.height.toFloat()
            }
            .drawBehind { drawRect(Color.Black.copy(alpha = progress.value * dragBackdrop(dragY, size.width))) }
            .dragToDismiss(
                enabled = settled && !zoomed,
                onDrag = { dragY += it },
                onRelease = { height ->
                    if (abs(dragY) > height / DISMISS_FRACTION) {
                        close()
                    } else {
                        scope.launch {
                            animate(dragY, 0f, animationSpec = tween(SPRING_BACK_MILLIS, easing = Decelerate)) { value, _ ->
                                dragY = value
                            }
                        }
                    }
                },
            ),
    ) {
        HorizontalPager(
            state = pager,
            reverseLayout = true,
            userScrollEnabled = settled && !zoomed,
            key = { page -> state.items.getOrNull(page)?.id ?: page },
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(haze)
                .graphicsLayer {
                    val p = progress.value
                    val origin = request.origin
                    if (origin != null && morphBack) {
                        val startScale = (origin.width / size.width).coerceIn(0.05f, 1f)
                        val scale = startScale + (1f - startScale) * p
                        scaleX = scale
                        scaleY = scale
                        translationX = (origin.center.x - size.width / 2f) * (1f - p)
                        translationY = (origin.center.y - size.height / 2f) * (1f - p) + dragY * p
                    } else {
                        alpha = p
                        translationY = dragY
                    }
                },
        ) { page ->
            val item = state.items.getOrNull(page) ?: return@HorizontalPager
            Box(Modifier.fillMaxSize().graphicsLayer { stackPage(page, pager, PAGE_GAP.toPx()) }) {
                if (item.isVideo) {
                    VideoPage(item, state.turnsOf(item.id), player, state::toggleChrome)
                } else {
                    PhotoPage(item, state.turnsOf(item.id), zoomOf(item.id), state::toggleChrome)
                }
            }
        }
        if (chromeShown) ViewerChrome(
            state = state,
            player = player,
            haze = haze,
            saver = saver,
            actions = actions,
            alpha = { progress.value * chromeAlpha * (1f - dragFraction(dragY, viewerWidth)) },
            onClose = ::close,
            onAction = { action ->
                close()
                action()
            },
            onStep = { delta ->
                val next = state.index + delta
                if (next in state.items.indices) {
                    scope.launch { pager.animateScrollToPage(next, animationSpec = tween(STEP_MILLIS, easing = EaseOutCubic)) }
                }
            },
        )
    }
}

/**
 * Telegram's swipe to close (`PhotoViewer.onTouchEvent`): a drag that has gone 30dp down or up
 * and twice as far vertically as sideways takes the page; let go past a sixth of the height it
 * closes, short of that it slides back over 250 ms. A sideways drag is left to the pager and a
 * zoomed photo pans instead.
 */
private fun Modifier.dragToDismiss(
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onRelease: (height: Float) -> Unit,
): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    val engageAt = 30.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var total = Offset.Zero
        var engaged = false
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } > 1) break
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            val delta = change.positionChange()
            if (!engaged) {
                if (change.isConsumed) break
                total += delta
                if (abs(total.y) >= engageAt && abs(total.y) / 2f > abs(total.x)) {
                    engaged = true
                    onDrag(total.y)
                    change.consume()
                } else if (abs(total.x) > viewConfiguration.touchSlop && abs(total.x) > abs(total.y)) {
                    break
                }
            } else {
                onDrag(delta.y)
                change.consume()
            }
        }
        if (engaged) onRelease(size.height.toFloat())
    }
}

/**
 * Telegram's page change (`PhotoViewer.onDraw`, the side images): the page on the left slides
 * with the finger, 15 dp apart from the one it uncovers; the page on the right does not move —
 * it lies under the other, at 70 % and transparent, and grows and shows as it is uncovered. So
 * going forward the next photo rises from under the one sliding away, and going back the
 * current one sinks as the previous slides over it. The pager is reversed (newest on the right),
 * so the left page is the later index and is placed, and drawn, on top.
 */
private fun GraphicsLayerScope.stackPage(page: Int, pager: PagerState, gap: Float) {
    val position = (pager.currentPage - page) + pager.currentPageOffsetFraction
    if (position > 0f) {
        val shown = (1f - position).coerceIn(0f, 1f)
        translationX = -position * size.width
        val scale = 1f - (1f - shown) * SIDE_SHRINK
        scaleX = scale
        scaleY = scale
        alpha = shown
    } else if (position < 0f) {
        translationX = position * gap
    }
}

/**
 * Telegram's depth behind the viewer: the screen under it is drawn 10 % larger while the
 * viewer is open and settles back to its size as the viewer opens or closes and as a photo is
 * dragged away (all of it at half the height), read in a graphics layer so nothing recomposes.
 */
@Stable
class ViewerBackdrop {
    internal var depth: () -> Float by mutableStateOf({ 0f })

    fun apply(scope: GraphicsLayerScope) {
        val scale = 1f + depth().coerceIn(0f, 1f) * BACKDROP_ZOOM
        scope.scaleX = scale
        scope.scaleY = scale
    }
}

/** The backdrop goes from black to half black over a quarter of the width, as Telegram's. */
private fun dragBackdrop(dragY: Float, width: Float): Float =
    maxOf(0.5f, 1f - dragFraction(dragY, width))

private fun dragFraction(dragY: Float, width: Float): Float {
    val reach = (width / 4f).coerceAtLeast(1f)
    return minOf(abs(dragY), reach) / reach
}

private val Decelerate = Easing { 1f - (1f - it) * (1f - it) }
private const val DISMISS_FRACTION = 6f
private const val SPRING_BACK_MILLIS = 250
private const val OPEN_MILLIS = 300
private const val CLOSE_MILLIS = 240
private const val CHROME_MILLIS = 220
private const val STEP_MILLIS = 220
private const val SIDE_SHRINK = 0.3f
private const val BACKDROP_ZOOM = 0.1f
private val PAGE_GAP = 15.dp
