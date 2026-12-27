package pw.komet.app.frontend.chats

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.filter
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.NavEaseOutQuint
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.WeakHashMap
import pw.komet.app.core.security.AppLock
import pw.komet.app.frontend.lock.LockGlyph
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/** `ValueAnimator`'s default curve, which Telegram's `actionBarColorAnimator` runs on. */
private val AccelerateDecelerate = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/** `CubicBezierInterpolator.DEFAULT`. */
private val DefaultEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

/**
 * How far the list has pushed the header's collapsing part under the action bar: Telegram's
 * `scrollYOffset` in `DialogsActivity`, which is not a quick-return offset but the first row's own
 * scroll, clamped to the collapsing height — the search field leaves and comes back with the list.
 * The collapsing part is taller than a row, so past the first row the depth is the rows above the
 * first visible one, each at the size it was last laid out at ([keyAt] names them): reckoned as
 * "rows above × the first visible row's size" it jumped at every row of another height — the archive
 * row, and the pinned chats' hairline, which brought the whole header back down at once.
 */
fun LazyListState.headerCollapse(max: Float, keyAt: (Int) -> Any?): Float {
    val index = firstVisibleItemIndex
    val offset = firstVisibleItemScrollOffset
    val visible = layoutInfo.visibleItemsInfo
    val sizes = rowSizes.getOrPut(this) { HashMap() }
    visible.forEach { sizes[it.key] = it.size }
    if (index == 0) return offset.toFloat().coerceAtMost(max)
    val typical = visible.firstOrNull { it.key is Long }?.size ?: visible.firstOrNull()?.size ?: return max
    var depth = offset.toFloat()
    for (above in 0 until index) {
        depth += keyAt(above)?.let(sizes::get) ?: typical
        if (depth >= max) return max
    }
    return depth.coerceAtMost(max)
}

private val rowSizes = WeakHashMap<LazyListState, HashMap<Any, Int>>()

/** Whether rows have gone under the header, which is when Telegram shows the header's shadow. */
fun LazyListState.scrolledUnderHeader(max: Float, slack: Float, keyAt: (Int) -> Any?): Boolean =
    headerCollapse(max, keyAt) > max - slack

/**
 * `checkAutoscrollToStories`: a list that comes to rest with the search field half gone finishes
 * the move to whichever side is nearer. With the stories row above the field, [stop] is where the
 * row ends, and each of the two is finished on its own.
 */
@Composable
fun SnapHeaderCollapse(listState: LazyListState, max: Float, enabled: Boolean, keyAt: (Int) -> Any?, stop: Float = 0f) {
    val rowKey by rememberUpdatedState(keyAt)
    LaunchedEffect(listState, max, enabled, stop) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .filter { !it }
            .collect {
                val offset = listState.headerCollapse(max, rowKey)
                if (offset <= 0f || offset >= max) return@collect
                val (low, high) = if (stop in 1f..<max) { if (offset < stop) 0f to stop else stop to max } else 0f to max
                if (offset == low || offset == high) return@collect
                val by = if (offset < (low + high) / 2) low - offset else high - offset
                listState.animateScrollBy(by, tween(250, easing = DefaultEase))
            }
    }
}

/**
 * The selection's share of the header, 0 to 1 over Telegram's `actionBarColorAnimator` (300 ms):
 * the search field collapses and the rows follow it up while the action mode comes in.
 */
@Composable
fun rememberActionModeProgress(selection: ChatSelectionState): State<Float> = animateFloatAsState(
    targetValue = if (selection.active) 1f else 0f,
    animationSpec = tween(300, easing = AccelerateDecelerate),
    label = "actionMode",
)

/**
 * Moves the list by [delta] in the same measure pass as a change of its top padding, so the
 * rows stay where they are while the space under the search field comes and goes — Telegram's
 * `scrollAdditionalOffset`. A scroll dispatched directly is measured at once, with the old
 * padding, and the rows jump for a frame.
 */
fun LazyListState.shiftBy(delta: Int) {
    requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset + delta)
}

/**
 * An action bar that turns into Telegram's action mode while chats are selected
 * (`ActionBar.showActionMode`): the bar's own content fades out as the action mode fades in over
 * 200 ms, and the action items grow from a tenth of their height. With bottom tabs Telegram closes
 * the mode with a cross ahead of the rolling count (`createActionMode`, `hasMainTabs`).
 */
@Composable
fun ChatListActionBar(
    selection: ChatSelectionState,
    chats: List<ChatPreview>,
    archiveMode: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val shown by animateFloatAsState(
        targetValue = if (selection.active) 1f else 0f,
        animationSpec = tween(200),
        label = "actionModeAlpha",
    )
    val showActions by remember { derivedStateOf { shown > 0f } }
    BackHandler(enabled = selection.active) { selection.clear() }
    Box(modifier) {
        Box(Modifier.graphicsLayer { alpha = 1f - shown }) { content() }
        if (showActions) {
            ActionMode(
                selection = selection,
                chats = chats,
                archiveMode = archiveMode,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = shown },
            )
        }
    }
}

@Composable
private fun ActionMode(
    selection: ChatSelectionState,
    chats: List<ChatPreview>,
    archiveMode: Boolean,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val actions = rememberChatListActions(selection)
    var deleting by remember { mutableStateOf<List<ChatPreview>?>(null) }
    var lastCount by remember { mutableIntStateOf(1) }
    if (selection.active) lastCount = selection.ids.size

    val itemsScale = remember { Animatable(0.1f) }
    LaunchedEffect(selection.active) {
        if (selection.active) {
            itemsScale.snapTo(0.1f)
            itemsScale.animateTo(1f, tween(200))
        }
    }

    val selected = chats.filter { it.id in selection }
    val readAction = ChatReadAction.forChats(selected)
    val anyPinned = selected.any { it.isPinned }
    val anyMuted = selected.any { it.isMuted }
    val category = selected.map { account.deleteCategory(it.id) }.distinct().singleOrNull()
    val itemModifier = Modifier.graphicsLayer {
        scaleY = itemsScale.value
        transformOrigin = TransformOrigin.Center
    }

    Row(
        modifier = modifier
            .background(cs.surface)
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionItem(Symbols.close, itemModifier) { selection.clear() }
        RollingCount(lastCount, Modifier.weight(1f))
        if (readAction != null) {
            ActionItem(readAction.icon, itemModifier, label = stringResource(readAction.label)) {
                actions.mark(selected, readAction)
            }
        }
        if (!archiveMode) {
            ActionItem(if (anyPinned) Symbols.keep_off else Symbols.keep, itemModifier) {
                actions.pin(selected, !anyPinned)
            }
        }
        ActionItem(if (anyMuted) Symbols.volume_up else Symbols.volume_off, itemModifier) {
            actions.mute(selected, !anyMuted)
        }
        ActionItem(if (archiveMode) Symbols.unarchive else Symbols.archive, itemModifier) {
            actions.archive(selected, !archiveMode)
        }
        if (category != null && selected.isNotEmpty()) {
            ActionItem(Symbols.delete, itemModifier) { deleting = selected }
        }
    }

    deleting?.let { targets ->
        val targetCategory = targets.map { account.deleteCategory(it.id) }.distinct().singleOrNull()
        if (targetCategory == null) {
            deleting = null
        } else {
            DeleteChatsSheet(
                chats = targets,
                category = targetCategory,
                onConfirm = { forAll ->
                    deleting = null
                    actions.delete(targets, forAll || targetCategory == DeleteCategory.OwnedGroup)
                },
                onDismiss = { deleting = null },
            )
        }
    }
}

@Composable
private fun ActionItem(icon: Int, modifier: Modifier = Modifier, label: String? = null, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .width(48.dp)
            .fillMaxHeight()
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(
            icon,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = if (label == null) Modifier else Modifier.clearAndSetSemantics { contentDescription = label },
        )
    }
}

/**
 * Telegram's `NumberTextView`: only the digits that changed move — up when the count grows, down
 * when it shrinks — over 150 ms, the old digit leaving as the new one arrives.
 */
@Composable
fun RollingCount(value: Int, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    var previous by remember { mutableIntStateOf(value) }
    val growing = remember(value) { value >= previous }
    SideEffect { previous = value }
    val text = value.toString()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        text.forEachIndexed { index, digit ->
            key(index) {
                AnimatedContent(
                    targetState = digit,
                    transitionSpec = {
                        val sign = if (growing) 1 else -1
                        (slideInVertically(tween(150)) { sign * it } + fadeIn(tween(150)))
                            .togetherWith(slideOutVertically(tween(150)) { -sign * it } + fadeOut(tween(150)))
                            .using(SizeTransform(clip = false))
                    },
                    label = "digit",
                ) { shown ->
                    Text(
                        text = shown.toString(),
                        color = cs.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

/**
 * The original's `_LockNowButton`, shown while the passcode is on: an open padlock that locks
 * the app at once and flies into the lock screen, fading out here as it leaves.
 */
@Composable
fun HeaderLockButton() {
    val enabled by AppLock.enabled.collectAsStateWithLifecycle()
    if (!enabled) return
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val glyphAlpha by animateFloatAsState(if (locked) 0f else 1f, tween(180), label = "lockNowAlpha")
    var glyph by remember { mutableStateOf<Rect?>(null) }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable {
                Haptics.tap(view)
                AppLock.lock(glyph)
            },
        contentAlignment = Alignment.Center,
    ) {
        LockGlyph(
            closed = 0f,
            color = cs.outline,
            holeColor = cs.surface,
            modifier = Modifier
                .size(24.dp)
                .onGloballyPositioned { glyph = it.boundsInRoot() }
                .graphicsLayer { alpha = glyphAlpha },
        )
    }
}

/** The search button the action bar gains once the search field has scrolled away (350 ms). */
@Composable
fun HeaderSearchButton(visible: Boolean, onClick: () -> Unit) {
    val shown by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(350, easing = NavEaseOutQuint),
        label = "searchButton",
    )
    val showButton by remember { derivedStateOf { shown > 0f } }
    if (!showButton) return
    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                alpha = shown
                val scale = 0.4f + 0.6f * shown
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(enabled = visible, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(Symbols.search, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
fun headerShadowAlpha(visible: Boolean): State<Float> =
    animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(350, easing = NavEaseOutQuint),
        label = "headerShadow",
    )
