package pw.komet.app.frontend.stories

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import pw.komet.app.frontend.widgets.Haptics
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import pw.komet.app.R
import pw.komet.app.data.stories.StoryPreview
import pw.komet.app.frontend.LocalAccountSession
import kotlin.math.pow
import kotlin.math.roundToInt

/** Where the fold starts and ends, in root pixels; written by the screen as it lays itself out. */
class StoriesFoldGeometry {
    var layerTop by mutableFloatStateOf(0f)
    var layerLeft by mutableFloatStateOf(0f)
    var headerTop by mutableFloatStateOf(0f)
    var barCenterY by mutableFloatStateOf(0f)
    var titleEnd by mutableFloatStateOf(0f)
}

/** The folded stack's own size (ring included) and the step between its pictures. */
val FoldedSize = 30.dp
val FoldedStep = 18.dp
val FoldedGap = 8.dp
private const val FOLDED = 3

/** `EASE_OUT_QUINT`, which Telegram's `DialogStoriesCell` moves the stories on. */
private val EaseOutQuint = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

/** How wide the toolbar keeps room for the stack at [progress]. */
fun foldedStackWidth(count: Int): androidx.compose.ui.unit.Dp =
    if (count <= 0) 0.dp else FoldedGap + FoldedSize + FoldedStep * (count.coerceAtMost(FOLDED) - 1)

internal data class FoldingStory(val ring: StoryPreview, val startOffset: Int)

/** Match by the lazy item's stable key. The creation cell still occupies space in the expanded row. */
@Composable
internal fun rememberFoldingStories(rings: List<StoryPreview>, rowState: LazyListState): State<List<FoldingStory>> =
    remember(rings, rowState) {
        val published = rings.filterNot { it.isEmpty }.associateBy { it.owner.ownerId }
        derivedStateOf {
            if (published.isEmpty()) return@derivedStateOf emptyList()
            val layout = rowState.layoutInfo
            layout.visibleItemsInfo.mapNotNull { item ->
                val ring = published[item.key] ?: return@mapNotNull null
                FoldingStory(ring, item.offset - layout.viewportStartOffset)
            }
        }
    }

/** Android's `OvershootInterpolator`, which Telegram throws the stories sideways with. */
private class Overshoot(private val tension: Float) : Easing {
    override fun transform(fraction: Float): Float {
        val t = fraction - 1f
        return t * t * ((tension + 1f) * t + tension) + 1f
    }
}

/** Telegram's `DialogStoriesCell.K`: past this share of the row the stories fly to the bar. */
private const val FLY_AT = 0.3f

/**
 * Telegram's `DialogStoriesCell` fold, laid over the chat list: once the list starts taking the
 * row away, the row itself is hidden and its visible pictures are drawn here, riding up with the
 * list. Past 30 % of the row (`K`) a haptic tick starts the flight — Telegram's `collapsedProgress2`,
 * 1000 ms on EASE_OUT_QUINT, the sideways move on an overshoot (750 ms, tension 0.95; back 350 ms,
 * 0.9) — and the collapse is the scroll times that animation, so the flight never jumps with the
 * finger: the first three shrink from 62 dp to [FoldedSize] and settle beside the title, each a little
 * behind the one before (^¼, ^½, ^1), the rest shrink and fade where they are, the names fade over
 * the first 40 % of the scroll. Coming back under 30 % plays it the other way. Everything that moves
 * is read in layout and draw only.
 */
@Composable
internal fun StoriesFoldLayer(
    stories: State<List<FoldingStory>>,
    geometry: StoriesFoldGeometry,
    collapse: () -> Float,
    rowHeight: Float,
    fade: () -> Float,
    onStackTap: () -> Unit,
) {
    val visible by stories
    if (visible.isEmpty()) return
    val density = LocalDensity.current
    val view = LocalView.current
    val currentCollapse by rememberUpdatedState(collapse)
    val currentFade by rememberUpdatedState(fade)
    fun scrolled() = if (rowHeight <= 0f) 0f else (currentCollapse() / rowHeight).coerceIn(0f, 1f)
    val folding by remember(rowHeight) { derivedStateOf { rowHeight > 0f && currentCollapse() > 0.5f } }
    val flying by remember(rowHeight) { derivedStateOf { scrolled() > FLY_AT } }
    val flight = remember { Animatable(if (flying) 1f else 0f) }
    val sideways = remember { Animatable(if (flying) 1f else 0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(flying) {
        if (first) {
            first = false
            flight.snapTo(if (flying) 1f else 0f)
            sideways.snapTo(if (flying) 1f else 0f)
            return@LaunchedEffect
        }
        Haptics.perform(view, HapticFeedbackConstants.KEYBOARD_TAP)
        coroutineScope {
            launch { flight.animateTo(if (flying) 1f else 0f, tween(1000, easing = EaseOutQuint)) }
            launch {
                sideways.animateTo(
                    if (flying) 1f else 0f,
                    if (flying) tween(750, easing = Overshoot(0.95f)) else tween(350, easing = Overshoot(0.9f)),
                )
            }
        }
    }
    val folded by remember(rowHeight) {
        derivedStateOf { currentFade() == 0f && rowHeight > 0f && currentCollapse() >= rowHeight * 0.95f && flight.value > 0.9f }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                val origin = it.positionInRoot()
                geometry.layerTop = origin.y
                geometry.layerLeft = origin.x
            },
    ) {
        if (!folding) return@Box
        val cell = with(density) { StoryAvatarSize.toPx() }
        val half = cell / 2f
        val gap = with(density) { FoldedGap.toPx() }
        val folded0 = with(density) { FoldedSize.toPx() }
        val step = with(density) { FoldedStep.toPx() }
        val drawnCount = if (flying) minOf(visible.size, FOLDED) else visible.size
        for (position in drawnCount - 1 downTo 0) {
            val (ring, startOffset) = visible[position]
            val startX = startOffset.toFloat()
            key(ring.owner.ownerId) {
                FoldingCell(
                    ring = ring,
                    showAddBadge = !folded,
                    modifier = Modifier
                        .offset {
                            val toCenterY = geometry.barCenterY - geometry.layerTop
                            val rowY = geometry.headerTop - geometry.layerTop - currentCollapse()
                            val fromY = maxOf(rowY, toCenterY - half)
                            if (position >= FOLDED) return@offset IntOffset(startX.roundToInt(), rowY.roundToInt())
                            val p = scrolled()
                            val q = (p * flight.value).pow(STAGGER[position])
                            val qx = (p * sideways.value).let { if (it > 0f) it.pow(STAGGER[position]) else it }
                            val toCenterX = geometry.titleEnd - geometry.layerLeft + gap + folded0 / 2f + step * position
                            val centerX = startX + half + (toCenterX - startX - half) * qx
                            val centerY = fromY + half + (toCenterY - fromY - half) * q
                            IntOffset((centerX - half).roundToInt(), (centerY - half).roundToInt())
                        }
                        .graphicsLayer {
                            val p = scrolled()
                            transformOrigin = TransformOrigin(0.5f, half / size.height)
                            if (position >= FOLDED) {
                                val s = 1f - 0.3f * p
                                scaleX = s
                                scaleY = s
                                alpha = (1f - p / FLY_AT).coerceIn(0f, 1f) * (1f - currentFade())
                            } else {
                                val q = (p * flight.value).pow(STAGGER[position])
                                val s = 1f + (folded0 / cell - 1f) * q
                                scaleX = s
                                scaleY = s
                                alpha = 1f - currentFade()
                            }
                        },
                    nameAlpha = { (1f - scrolled() / 0.4f).coerceIn(0f, 1f) },
                )
            }
        }
        if (folded) {
            val count = visible.size.coerceAtMost(FOLDED)
            val stackTapLabel = stringResource(R.string.story_profile_show)
            val stackWidth = foldedStackWidth(count) - FoldedGap
            val touchWidth = stackWidth.coerceAtLeast(StoryActionSize)
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (geometry.titleEnd - geometry.layerLeft + gap - (touchWidth - stackWidth).toPx() / 2f).roundToInt(),
                            (geometry.barCenterY - geometry.layerTop - StoryActionSize.toPx() / 2f).roundToInt(),
                        )
                    }
                    .size(touchWidth, StoryActionSize)
                    .semantics { contentDescription = stackTapLabel }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onStackTap),
            )
        }
    }
}

private val STAGGER = floatArrayOf(0.25f, 0.5f, 1f)

@Composable
private fun FoldingCell(ring: StoryPreview, showAddBadge: Boolean, modifier: Modifier, nameAlpha: () -> Float) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val own = ring.owner.ownerId == account.accountId
    val look = rememberStoryOwnerLook(ring.owner.ownerId)
    val name = if (own) stringResource(R.string.story_ring_your_story) else look.name ?: stringResource(R.string.call_unknown_name)
    Column(modifier.size(StoryAvatarSize, storyRowHeight()).clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
        StoryCellAvatar(ring, look, name, own && showAddBadge, Modifier.background(cs.surface, CircleShape))
        Box(Modifier.weight(1f))
        StoryCaption(name, ring, Modifier.graphicsLayer { alpha = nameAlpha() })
    }
}

/** Keeps [width] × [progress] free in a row — the toolbar's room for the stack — read in layout. */
@Composable
internal fun FoldRoom(stories: State<List<FoldingStory>>, progress: () -> Float) {
    Layout(content = {}) { _, _ ->
        val width = foldedStackWidth(stories.value.size)
        layout((width.toPx() * progress().coerceIn(0f, 1f)).roundToInt(), 0) {}
    }
}
