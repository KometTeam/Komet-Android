package pw.komet.app.frontend.widgets

import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.ui.theme.LocalSurfaceTintPreview
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlin.math.abs
import kotlin.math.hypot
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TransitionMillis = 150
private const val ProfileMillis = 180
private const val ProfileStartDelayMillis = 50L

/**
 * Telegram's screen change (`ActionBarLayout.startLayoutAnimation`): 150 ms on
 * `DecelerateInterpolator(1.5)`; the screen coming in fades in from 48dp to the right, the one
 * leaving fades out the same 48dp to the right, and the screen underneath never moves.
 */
private fun telegramDecelerate(t: Float): Float {
    val left = 1f - t.coerceIn(0f, 1f)
    return 1f - left * left * left
}

private val ScreenShift = 48.dp

/**
 * [Profile] is Telegram's chat → profile transition (`ProfileActivity.onCustomTransitionAnimation`):
 * 180 ms, posted 50 ms late so the profile is laid out first, and the screen underneath stays
 * exactly where it is — the profile's own parts move, nothing slides or dims.
 */
/** The original's `AppMotion.of`: a screen change takes no time while animations are off. */
private fun motion(millis: Int): Int = if (AppearanceConfig.motion) millis else 0

internal sealed class ScreenTransition(val millis: Int) {
    data object Horizontal : ScreenTransition(TransitionMillis)
    data object Profile : ScreenTransition(ProfileMillis)
    sealed class FromBounds(val boundsInRoot: () -> Rect?, val openingBounds: Rect?, millis: Int) : ScreenTransition(millis)
    class ButtonReveal(origin: () -> Rect?, initial: Rect) : FromBounds(origin, initial, 280)
    class Recorder(origin: () -> Rect?, initial: Rect?) : FromBounds(origin, initial, 300)
}

internal class ScreenEntry(
    val screenName: String,
    val transition: ScreenTransition,
    val content: @Composable () -> Unit,
) {
    val viewModelStoreOwner = ScreenViewModelStoreOwner()
}

class ScreenNavigator(private val scope: CoroutineScope) {
    internal val stack = mutableStateListOf<ScreenEntry>()
    internal val progress = Animatable(0f)
    internal var closing by mutableStateOf(false)
        private set

    /** How far the top screen has been dragged right by the swipe back, in pixels. */
    internal var swipeX by mutableFloatStateOf(0f)
    private var job: Job? = null

    val canPop: Boolean get() = stack.isNotEmpty()

    internal val canSwipe: Boolean get() = stack.isNotEmpty() && job?.isActive != true && swipeHolds == 0

    private var swipeHolds by mutableIntStateOf(0)

    /**
     * Turns the swipe back off until the returned release is called — for an overlay inside a
     * screen, such as the media viewer, whose own sideways swipes must never take the screen
     * away. Holding it off is the only safe way: consuming the drag on its way up also cancels
     * the overlay's own pager, which checks after its main pass whether anyone took it.
     */
    fun holdSwipe(): () -> Unit {
        swipeHolds++
        var released = false
        return {
            if (!released) {
                released = true
                swipeHolds--
            }
        }
    }

    /**
     * Telegram's release of a swipe back (`ActionBarLayout.onTouchEvent`): short of a third of
     * the width and without a fling of 3500 px/s the screen slides back, over max(320 ms × the
     * way left, 120 ms); otherwise it slides off, over max(200 ms × the way left, 50 ms), both
     * on EASE_OUT_QUINT, and the screen is gone without the fade a back press plays.
     */
    internal fun releaseSwipe(width: Float, velocityX: Float, velocityY: Float) {
        if (!canSwipe || width <= 0f) {
            swipeX = 0f
            return
        }
        val flung = velocityX >= FLING_VELOCITY && velocityX > abs(velocityY)
        settleSwipe(width, leave = swipeX >= width / 3f || flung)
    }

    /** Ends a swipe the way it was decided: the top screen slides off and is gone, or slides back. */
    internal fun settleSwipe(width: Float, leave: Boolean) {
        if (!canSwipe || width <= 0f) {
            swipeX = 0f
            return
        }
        val back = !leave
        job = scope.launch {
            val from = swipeX
            val target = if (back) 0f else width
            val share = abs(target - from) / width
            val millis = if (back) maxOf((320 * share).toInt(), 120) else maxOf((200 * share).toInt(), 50)
            animate(from, target, animationSpec = tween(motion(millis), easing = EaseOutQuint)) { value, _ -> swipeX = value }
            if (!back) {
                stack.removeAt(stack.lastIndex).viewModelStoreOwner.viewModelStore.clear()
                progress.snapTo(1f)
            }
            swipeX = 0f
        }
    }

    fun push(screenName: String, screen: @Composable () -> Unit) {
        push(screenName, ScreenTransition.Horizontal, screen)
    }

    fun pushProfile(screenName: String, screen: @Composable () -> Unit) {
        push(screenName, ScreenTransition.Profile, screen)
    }

    internal fun pushFromButton(screenName: String, boundsInRoot: () -> Rect?, screen: @Composable () -> Unit) {
        val bounds = boundsInRoot()
        val transition = if (bounds == null || bounds.isEmpty) ScreenTransition.Horizontal
            else ScreenTransition.ButtonReveal(boundsInRoot, bounds)
        push(screenName, transition, screen)
    }

    internal fun pushRecorder(screenName: String, origin: () -> Rect?, screen: @Composable () -> Unit) {
        push(screenName, ScreenTransition.Recorder(origin, origin()?.takeUnless { it.isEmpty }), screen)
    }

    private fun push(screenName: String, transition: ScreenTransition, screen: @Composable () -> Unit) {
        if (job?.isActive == true) return
        job?.cancel()
        job = scope.launch {
            progress.snapTo(0f)
            stack.add(ScreenEntry(screenName, transition, screen))
            if (transition == ScreenTransition.Profile && AppearanceConfig.motion) delay(ProfileStartDelayMillis)
            progress.animateTo(1f, tween(motion(transition.millis), easing = LinearEasing))
        }
    }

    /**
     * Swaps the top screen for another without animating out first: a pop starts an
     * animation, and a push made while it runs is dropped.
     */
    fun replaceTop(screenName: String, screen: @Composable () -> Unit) {
        if (stack.isEmpty()) {
            push(screenName, screen)
            return
        }
        job?.cancel()
        job = scope.launch {
            stack.removeAt(stack.lastIndex).viewModelStoreOwner.viewModelStore.clear()
            stack.add(ScreenEntry(screenName, ScreenTransition.Horizontal, screen))
            progress.snapTo(1f)
        }
    }

    /**
     * Opens a screen from outside the app — a notification. Whatever was open is dropped, so
     * back from it leads to the chat list and not into some unrelated chat.
     */
    fun openOnTop(screenName: String, screen: @Composable () -> Unit) {
        if (stack.isEmpty()) {
            job?.cancel()
            job = null
            push(screenName, screen)
            return
        }
        job?.cancel()
        job = scope.launch {
            swipeX = 0f
            while (stack.isNotEmpty()) {
                stack.removeAt(stack.lastIndex).viewModelStoreOwner.viewModelStore.clear()
            }
            stack.add(ScreenEntry(screenName, ScreenTransition.Horizontal, screen))
            progress.snapTo(1f)
        }
    }

    /** How many screens are pushed; a screen reads it as it opens to learn its own place. */
    val depth: Int get() = stack.size

    /**
     * Closes the screen at [index] and every screen above it at once: the top one leaves as a
     * back press would, the ones between are dropped under it.
     */
    fun dismissFrom(index: Int) {
        if (index !in stack.indices) return
        while (stack.lastIndex > index) {
            stack.removeAt(index).viewModelStoreOwner.viewModelStore.clear()
        }
        job?.cancel()
        job = null
        pop()
    }

    /** Back to the screen under the whole stack — after the chat the profile belongs to is gone. */
    fun popToRoot() {
        while (stack.size > 1) {
            stack.removeAt(stack.lastIndex - 1).viewModelStoreOwner.viewModelStore.clear()
        }
        job?.cancel()
        job = null
        pop()
    }

    /** A screen that finishes loading during its entrance can safely request its own dismissal. */
    internal fun popWhenReady(screenName: String) {
        val entry = stack.lastOrNull()?.takeIf { it.screenName == screenName } ?: return
        val transition = job
        if (transition?.isActive != true) {
            pop()
            return
        }
        scope.launch {
            transition.join()
            if (stack.lastOrNull() === entry) pop()
        }
    }

    fun pop() {
        val leaving = stack.lastOrNull()?.transition ?: return
        if (job?.isActive == true && (leaving !is ScreenTransition.FromBounds || closing || swipeX > 0f)) return
        job?.cancel()
        job = scope.launch {
            closing = true
            try {
                progress.animateTo(0f, tween(motion(leaving.millis), easing = LinearEasing))
                stack.removeAt(stack.lastIndex).viewModelStoreOwner.viewModelStore.clear()
                if (stack.isNotEmpty()) progress.snapTo(1f)
            } finally {
                closing = false
            }
        }
    }
}

@Stable
class ScreenTransitionProgress internal constructor(private val provider: () -> Float) {
    val value: Float get() = provider().coerceIn(0f, 1f)
}

val LocalScreenNavigator = staticCompositionLocalOf<ScreenNavigator?> { null }
val LocalScreenTransitionProgress = staticCompositionLocalOf { ScreenTransitionProgress { 1f } }

/**
 * True while the screen is fully covered by another one and not drawn. Endless decorative
 * animations (typing dots) stop then: a hidden screen still composes, and its animations kept
 * asking for frames under an open chat.
 */
val LocalScreenHidden = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/** A retained page adopts palette changes when it next contributes pixels to a transition. */
@Composable
internal fun RetainedScreenTheme(hidden: State<Boolean>, content: @Composable () -> Unit) {
    val covered = hidden.value
    val inherited = MaterialTheme.colorScheme
    // Capture on entry to the covered branch. The page itself keeps its composition and scroll.
    val colors = if (covered) remember { inherited } else inherited
    val preview = if (covered) null else LocalSurfaceTintPreview.current
    CompositionLocalProvider(LocalScreenHidden provides hidden, LocalSurfaceTintPreview provides preview) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}

/** A retained page may still be flinging when the last part of it leaves the viewport. */
@Composable
internal fun StopScrollWhenHidden(scroll: ScrollableState) {
    if (LocalScreenHidden.current.value) {
        LaunchedEffect(scroll) {
            if (scroll.isScrollInProgress) scroll.stopScroll(MutatePriority.PreventUserInput)
        }
    }
}

@Composable
fun rememberScreenNavigator(): ScreenNavigator {
    val scope = rememberCoroutineScope()
    return remember { ScreenNavigator(scope) }
}

@Composable
fun ScreenNavigatorHost(navigator: ScreenNavigator, base: @Composable () -> Unit) {
    val surface = MaterialTheme.colorScheme.surface
    val keyboard = LocalSoftwareKeyboardController.current
    BoxWithConstraints(Modifier.fillMaxSize().swipeBack(navigator) { keyboard?.hide() }) {
        val shiftPx = with(LocalDensity.current) { ScreenShift.toPx() }
        val widthPx = constraints.maxWidth.toFloat()
        val stack = navigator.stack
        val baseHidden = remember(navigator) {
            derivedStateOf {
                stack.size > 1 || (stack.isNotEmpty() &&
                    navigator.progress.value >= 1f && !navigator.closing && navigator.swipeX == 0f)
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (baseHidden.value) 0f else 1f }
                .drawWithContent {
                    drawContent()
                    if (stack.size == 1 && stack.last().transition !is ScreenTransition.FromBounds) {
                        drawSwipeScrim(navigator.swipeX, widthPx)
                    }
                },
        ) {
            RetainedScreenTheme(baseHidden, base)
        }

        PredictiveBackHandler(enabled = navigator.canPop) { events ->
            var followed = false
            try {
                events.collect { event ->
                    if (!navigator.canSwipe) return@collect
                    if (!followed) keyboard?.hide()
                    followed = true
                    navigator.swipeX = event.progress * widthPx
                }
                if (followed && navigator.swipeX > 0f) navigator.settleSwipe(widthPx, leave = true) else navigator.pop()
            } catch (cancelled: CancellationException) {
                if (followed) navigator.settleSwipe(widthPx, leave = false)
                throw cancelled
            }
        }

        stack.forEachIndexed { index, entry ->
            key(entry) {
                val isTop = index == stack.lastIndex
                val isProfileTop = isTop && entry.transition == ScreenTransition.Profile
                val reveal = if (isTop) entry.transition as? ScreenTransition.FromBounds else null
                val blockerInteraction = remember(entry) { MutableInteractionSource() }
                val hidden = remember(navigator, index, isTop) {
                    derivedStateOf {
                        !isTop && (index < stack.lastIndex - 1 ||
                            (navigator.progress.value >= 1f && !navigator.closing && navigator.swipeX == 0f))
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (!isTop) {
                                alpha = if (hidden.value) 0f else 1f
                            } else if (reveal != null) {
                                translationX = 0f
                            } else if (isProfileTop) {
                                translationX = navigator.swipeX
                            } else {
                                val p = navigator.progress.value
                                val closing = navigator.closing
                                val f = telegramDecelerate(if (closing) 1f - p else p)
                                alpha = if (closing) 1f - f else f
                                translationX = shiftPx * if (closing) f else 1f - f
                                translationX += navigator.swipeX
                            }
                        }
                        .then(if (reveal == null) Modifier else originReveal(reveal, navigator))
                        .drawWithContent {
                            drawContent()
                            if (index == stack.lastIndex - 1 && stack.last().transition !is ScreenTransition.FromBounds) {
                                drawSwipeScrim(navigator.swipeX, widthPx)
                            }
                        }
                        .then(if (isTop && reveal == null) Modifier.drawBehind { drawSwipeShadow(navigator.swipeX, widthPx) } else Modifier)
                        .let { if (isProfileTop) it else it.background(surface) },
                ) {
                    if (isTop) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = blockerInteraction,
                                    indication = null,
                                    onClick = {},
                                ),
                        )
                    }
                    val transitionProgress = remember(navigator, isTop) {
                        ScreenTransitionProgress {
                            if (isTop) navigator.progress.value else 1f
                        }
                    }
                    CompositionLocalProvider(
                        LocalScreenTransitionProgress provides transitionProgress,
                        LocalViewModelStoreOwner provides entry.viewModelStoreOwner,
                    ) {
                        RetainedScreenTheme(hidden, entry.content)
                    }
                }
            }
        }
    }
}

/** Clip the incoming screen in its own coordinate system while the source stays in the root. */
@Composable
private fun originReveal(transition: ScreenTransition.FromBounds, navigator: ScreenNavigator): Modifier {
    val hostOrigin = remember(transition) { LayoutRef(Offset.Zero) }
    val tint = MaterialTheme.colorScheme.primary
    return Modifier.onGloballyPositioned { hostOrigin.value = it.positionInRoot() }.drawWithCache {
        val outline = Path()
        val full = Rect(Offset.Zero, size)
        onDrawWithContent {
            val fraction = navigator.progress.value * (1f - (navigator.swipeX / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f))
            if (fraction >= 1f) {
                drawContent()
            } else if (fraction > 0f) {
                val bounds = (transition.boundsInRoot()?.takeUnless { it.isEmpty } ?: transition.openingBounds)
                    ?.translate(-hostOrigin.value)
                val progress = FastOutSlowInEasing.transform(fraction)
                outline.reset()
                when (transition) {
                    is ScreenTransition.ButtonReveal -> {
                        val button = bounds ?: full
                        val center = Offset(button.center.x.coerceIn(0f, size.width), button.center.y.coerceIn(0f, size.height))
                        val end = hypot(maxOf(center.x, size.width - center.x), maxOf(center.y, size.height - center.y))
                        val start = minOf(button.width, button.height) / 2f
                        outline.addOval(Rect(center, start + (end - start) * progress))
                        clipPath(outline) {
                            this@onDrawWithContent.drawContent()
                            drawRect(tint, alpha = 0.12f * (1f - progress))
                        }
                    }
                    is ScreenTransition.Recorder -> {
                        val frame = lerp(bounds ?: full.translate(0f, 100.dp.toPx()), full, progress)
                        val rounding = (bounds?.minDimension?.div(2f) ?: 8.dp.toPx()) * (1f - progress)
                        outline.addRoundRect(RoundRect(frame, CornerRadius(rounding)))
                        clipPath(outline) {
                            val scale = maxOf(frame.width / size.width, frame.height / size.height)
                            withTransform({
                                translate(frame.center.x - center.x, frame.center.y - center.y)
                                scale(scale, scale, center)
                            }) { this@onDrawWithContent.drawContent() }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Telegram's swipe back: a drag that has gone 0.4cm right and three times further sideways than
 * down takes the top screen, which then follows the finger exactly; a quick flick right does the
 * same without the 0.4cm. Anything under the finger that already took the drag — a pager, a
 * slider, a list scrolling — keeps it, because this runs after the screens have seen the events.
 */
private fun Modifier.swipeBack(navigator: ScreenNavigator, onBegin: () -> Unit): Modifier =
    pointerInput(navigator) {
        val engageAt = (0.4f * CENTIMETRE_DP).dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!navigator.canSwipe) return@awaitEachGesture
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var start: Float? = null
            var taken = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                tracker.addPosition(change.uptimeMillis, change.position)
                if (!change.pressed) break
                val begun = start
                if (begun == null) {
                    if (taken) continue
                    if (change.isConsumed) {
                        taken = true
                        continue
                    }
                    val dx = change.position.x - down.position.x
                    val dy = abs(change.position.y - down.position.y)
                    if (dx >= engageAt && dx / 3f > dy) {
                        start = change.position.x
                        onBegin()
                        change.consume()
                    } else if ((dy > viewConfiguration.touchSlop && dy > dx) || dx < -viewConfiguration.touchSlop) {
                        taken = true
                    }
                    continue
                }
                navigator.swipeX = maxOf(0f, change.position.x - begun)
                change.consume()
            }
            val velocity = tracker.calculateVelocity()
            if (start != null || (!taken && velocity.x >= FLING_VELOCITY && velocity.x > abs(velocity.y))) {
                navigator.releaseSwipe(size.width.toFloat(), velocity.x, velocity.y)
            }
        }
    }

/** The dark over the screen underneath: up to 120/255 black, fading as the top one leaves. */
private fun DrawScope.drawSwipeScrim(swipeX: Float, width: Float) {
    if (swipeX <= 0f || width <= 0f) return
    val opacity = ((width - swipeX) / width).coerceIn(0f, 0.8f)
    drawRect(Color.Black.copy(alpha = 120f / 255f * opacity))
}

/** The shadow along the left edge of the screen being swiped away, gone in its last 20dp. */
private fun DrawScope.drawSwipeShadow(swipeX: Float, width: Float) {
    if (swipeX <= 0f) return
    val strength = ((width - swipeX) / 20.dp.toPx()).coerceIn(0f, 1f)
    val shadow = 8.dp.toPx()
    drawRect(
        brush = Brush.horizontalGradient(
            listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f * strength)),
            startX = -shadow,
            endX = 0f,
        ),
        topLeft = Offset(-shadow, 0f),
        size = Size(shadow, size.height),
    )
}

private val EaseOutQuint = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
private const val FLING_VELOCITY = 3500f
private const val CENTIMETRE_DP = 160f / 2.54f
