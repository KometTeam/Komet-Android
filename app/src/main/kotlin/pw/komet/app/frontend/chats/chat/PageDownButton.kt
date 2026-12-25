package pw.komet.app.frontend.chats.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.frontend.widgets.KometPill
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import androidx.compose.ui.unit.Dp

/**
 * When the "to the bottom" button shows, the way Telegram's `ChatActivity` decides it: after the
 * reader has scrolled away from the newest messages by [threshold], and until they scroll back
 * by as much or reach the bottom. It listens to the list's own scrolling, so a programmatic
 * jump does not count — the screen still shows the button for a far position or a return
 * anchor. [unseen] counts messages that arrived while the reader was up the history.
 */
@Stable
class PageDownState(private val threshold: Float) : NestedScrollConnection {
    var shownByScroll by mutableStateOf(false)
        private set
    var unseen by mutableIntStateOf(0)
        private set
    private var travel = 0f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val dy = consumed.y
        if (!shownByScroll) {
            travel = if (dy > 0f) travel + dy else 0f
            if (travel > threshold) {
                shownByScroll = true
                travel = 0f
            }
        } else {
            travel = if (dy < 0f) travel + dy else 0f
            if (travel < -threshold) {
                shownByScroll = false
                travel = 0f
            }
        }
        return Offset.Zero
    }

    fun arrived() {
        unseen++
    }

    fun reachedBottom() {
        shownByScroll = false
        unseen = 0
        travel = 0f
    }
}

/**
 * Telegram's page-down button (`ChatActivitySideControlsButtonsLayout`): it comes and goes over
 * 280 ms, decelerating, rising 80dp from below while it grows from 0.7 and fades in. The count
 * of what arrived below sits on its top edge and rolls when it changes.
 */
@Composable
fun PageDownButton(
    visible: Boolean,
    unseen: Int,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int = Symbols.keyboard_arrow_down,
    iconSize: Dp = 26.dp,
) {
    val cs = MaterialTheme.colorScheme
    val t by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(SHOW_MILLIS, easing = Decelerate),
        label = "pageDown",
    )
    val badge by animateFloatAsState(
        targetValue = if (unseen > 0) 1f else 0f,
        animationSpec = tween(SHOW_MILLIS, easing = Decelerate),
        label = "pageDownBadge",
    )
    if (t <= 0f) return
    Box(
        modifier.graphicsLayer {
            alpha = t
            val scale = 0.7f + 0.3f * t
            scaleX = scale
            scaleY = scale
            translationY = RISE.toPx() * (1f - t)
        },
    ) {
        KometPill(
            color = cs.surfaceContainerHigh,
            shape = CircleShape,
            elevated = true,
            onTap = onTap,
        ) {
            Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                SymbolIcon(icon, color = cs.onSurface, size = iconSize, weight = 500)
            }
        }
        if (badge > 0f) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-10).dp)
                    .graphicsLayer {
                        scaleX = badge
                        scaleY = badge
                        alpha = badge
                    }
                    .defaultMinSize(minWidth = 22.dp)
                    .height(22.dp)
                    .background(cs.primary, RoundedCornerShape(11.dp))
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = unseen.coerceAtLeast(1),
                    transitionSpec = {
                        val up = targetState > initialState
                        (slideInVertically(tween(ROLL_MILLIS)) { if (up) it else -it }) togetherWith
                            (slideOutVertically(tween(ROLL_MILLIS)) { if (up) -it else it })
                    },
                    label = "pageDownCount",
                ) { count ->
                    Text(
                        text = if (count > 999) "999+" else count.toString(),
                        color = cs.onPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

private val Decelerate = Easing { 1f - (1f - it) * (1f - it) }
private val RISE = 80.dp
private const val SHOW_MILLIS = 280
private const val ROLL_MILLIS = 200
