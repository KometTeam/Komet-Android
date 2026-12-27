package pw.komet.app.frontend.chats.info

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import pw.komet.app.R

/** What the profile's lower half shows, Telegram's `SharedMediaLayout` pages. */
enum class ProfileTab(val shared: SharedContentKind?) {
    Members(null),
    Media(SharedContentKind.MEDIA),
    Files(SharedContentKind.FILES),
    Voice(SharedContentKind.VOICE),
    Links(SharedContentKind.LINKS),
    CommonGroups(null),
}

val ProfileTabStripHeight = 48.dp

/**
 * Where the strip's bar stands, in tabs: the selected tab's index at rest, between two while a
 * swipe below the strip is under way (`tabSwipe`) — the page itself changes only when the finger
 * lets go (the owner's choice; Telegram's pages follow the finger too).
 */
class ProfileTabIndicator {
    val position = Animatable(0f)
}

/**
 * Telegram's `ScrollSlidingTextTabStrip`: text tabs that scroll sideways when they do not fit,
 * the active one in the accent colour over a 3 dp bar that slides to it — and follows a swipe.
 */
@Composable
fun ProfileTabStrip(
    tabs: List<ProfileTab>,
    selected: ProfileTab,
    onSelect: (ProfileTab) -> Unit,
    indicator: ProfileTabIndicator,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val bounds = remember { mutableStateMapOf<ProfileTab, Pair<Float, Float>>() }
    val index = tabs.indexOf(selected).coerceAtLeast(0)
    var placed by remember { mutableStateOf(false) }
    val target = bounds[selected]
    LaunchedEffect(index, target != null) {
        val (x, width) = target ?: return@LaunchedEffect
        if (!placed) {
            placed = true
            indicator.position.snapTo(index.toFloat())
            return@LaunchedEffect
        }
        val spec = tween<Float>(220, easing = FastOutSlowInEasing)
        coroutineScope {
            launch { indicator.position.animateTo(index.toFloat(), spec) }
            launch {
                val viewport = scroll.viewportSize.toFloat()
                val wanted = (x + width / 2f - viewport / 2f).coerceIn(0f, scroll.maxValue.toFloat())
                scroll.animateScrollTo(wanted.toInt(), spec)
            }
        }
    }
    fun barAt(position: Float): Pair<Float, Float> {
        val low = position.toInt().coerceIn(0, tabs.lastIndex)
        val high = (low + 1).coerceAtMost(tabs.lastIndex)
        val t = (position - low).coerceIn(0f, 1f)
        val a = bounds[tabs[low]] ?: return 0f to 0f
        val b = bounds[tabs[high]] ?: a
        return (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
    }
    Box(modifier.fillMaxWidth().height(ProfileTabStripHeight).background(cs.surface)) {
        Box(Modifier.fillMaxWidth().fillMaxHeight().horizontalScroll(scroll)) {
            Row(Modifier.fillMaxHeight().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEach { tab ->
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .onPlaced { bounds[tab] = it.positionInParentX() to it.size.width.toFloat() }
                            .clickable { onSelect(tab) }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(tab.label()),
                            color = if (tab == selected) cs.primary else cs.onSurfaceVariant,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.W500,
                            maxLines = 1,
                        )
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .height(3.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val padding = 8.dp.toPx()
                        translationX = padding + barAt(indicator.position.value).first
                    }
                    .layout { measurable, constraints ->
                        val width = barAt(indicator.position.value).second.toInt().coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
                    .background(cs.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
            )
        }
        HorizontalDivider(
            modifier = Modifier.align(Alignment.BottomCenter),
            thickness = 0.5.dp,
            color = cs.outlineVariant,
        )
    }
}

private fun androidx.compose.ui.layout.LayoutCoordinates.positionInParentX(): Float =
    parentLayoutCoordinates?.localPositionOf(this, androidx.compose.ui.geometry.Offset.Zero)?.x ?: 0f

private fun ProfileTab.label(): Int = when (this) {
    ProfileTab.Members -> R.string.chat_info_tab_members
    ProfileTab.Media -> R.string.chat_info_tab_media
    ProfileTab.Files -> R.string.chat_info_tab_files
    ProfileTab.Voice -> R.string.chat_info_tab_voice
    ProfileTab.Links -> R.string.chat_info_tab_links
    ProfileTab.CommonGroups -> R.string.notifications_groups_label
}

/** Lets a row ignore the list's side padding, as Telegram's media grid runs edge to edge. */
fun Modifier.bleed(side: Dp): Modifier = layout { measurable, constraints ->
    val extra = side.roundToPx() * 2
    val width = constraints.maxWidth + extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

/**
 * Turning the shared-media pages with a sideways swipe below [top], as Telegram's
 * `SharedMediaLayout` does. Only a swipe toward a page that exists is taken: one toward the
 * edge is left alone, so swiping right on the first page still goes back.
 */
fun Modifier.tabSwipe(
    top: () -> Float,
    canGo: (Int) -> Boolean,
    onGo: (Int) -> Unit,
    indicator: ProfileTabIndicator,
    selectedIndex: () -> Int,
): Modifier = composed {
    val currentTop by rememberUpdatedState(top)
    val currentCanGo by rememberUpdatedState(canGo)
    val currentOnGo by rememberUpdatedState(onGo)
    val currentIndex by rememberUpdatedState(selectedIndex)
    val scope = rememberCoroutineScope()
    fun follow(fraction: Float) {
        scope.launch { indicator.position.snapTo(currentIndex() + fraction) }
    }
    fun springBack() {
        scope.launch { indicator.position.animateTo(currentIndex().toFloat(), tween(220, easing = FastOutSlowInEasing)) }
    }
    pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop
        val distance = 56.dp.toPx()
        val flick = 900.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.position.y < currentTop()) return@awaitEachGesture
            val velocity = VelocityTracker()
            velocity.addPosition(down.uptimeMillis, down.position)
            var dx = 0f
            var dy = 0f
            var direction = 0
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                velocity.addPosition(change.uptimeMillis, change.position)
                if (!change.pressed) {
                    if (direction != 0) {
                        val vx = velocity.calculateVelocity().x
                        if (abs(dx) > distance || abs(vx) > flick && (vx < 0) == (direction > 0)) currentOnGo(direction) else springBack()
                        change.consume()
                    }
                    break
                }
                val delta = change.positionChange()
                dx += delta.x
                if (direction == 0) {
                    if (change.isConsumed) break
                    dy += delta.y
                    if (abs(dx) > slop && abs(dx) > abs(dy) * 2) {
                        val wanted = if (dx < 0) 1 else -1
                        if (!currentCanGo(wanted)) break
                        direction = wanted
                    } else if (abs(dy) > slop) {
                        break
                    }
                }
                if (direction != 0) {
                    change.consume()
                    follow((-dx / size.width.coerceAtLeast(1)).let { if (direction > 0) it.coerceIn(0f, 1f) else it.coerceIn(-1f, 0f) })
                }
            }
            if (direction != 0 && indicator.position.value != currentIndex().toFloat() && !indicator.position.isRunning) springBack()
        }
    }
}
