package pw.komet.app.frontend.chats.chat

import pw.komet.app.frontend.widgets.Haptics
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import kotlin.math.abs

/**
 * Telegram's swipe to reply (`ChatActivity`'s sliding cell): a message dragged left follows the
 * finger up to 80dp. The drag is taken once it has gone 0.4cm left and three times further
 * sideways than down, which leaves vertical scrolling to the list. A 32dp button rides in from
 * the right edge after 20dp, its outline closes over the next 30dp and it fills with a spring
 * once full; at 50dp the phone ticks, and letting go past it starts the reply. An outgoing
 * bubble already sits at the edge, so its button travels half as far, as in Telegram.
 */
@Composable
fun SwipeToReply(
    enabled: Boolean,
    outgoing: Boolean,
    onReply: () -> Unit,
    content: @Composable () -> Unit,
) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val reply by rememberUpdatedState(onReply)
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current

    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val engageAt = (0.4f * CENTIMETRE_DP).dp.toPx()
                val maxShift = 80.dp.toPx()
                val replyAt = 50.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var total = Offset.Zero
                    var engagedAt: Float? = null
                    var ticked = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        total += change.positionChange()
                        val start = engagedAt
                        if (start == null) {
                            if (change.isConsumed) break
                            if (total.x <= -engageAt && abs(total.x) / 3f > abs(total.y)) {
                                engagedAt = total.x
                                change.consume()
                            } else if (abs(total.y) > viewConfiguration.touchSlop || total.x > viewConfiguration.touchSlop) {
                                break
                            }
                            continue
                        }
                        val shift = (total.x - start).coerceIn(-maxShift, 0f)
                        if (abs(shift) >= replyAt && !ticked) {
                            Haptics.perform(view, HapticFeedbackConstants.KEYBOARD_TAP)
                            ticked = true
                        } else if (abs(shift) < replyAt) {
                            ticked = false
                        }
                        scope.launch { offset.snapTo(shift) }
                        change.consume()
                    }
                    if (engagedAt != null) {
                        if (abs(offset.value) >= replyAt) reply()
                        scope.launch { offset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                    }
                }
            },
    ) {
        Box(Modifier.graphicsLayer { translationX = offset.value }) { content() }
        val showAt = with(density) { SHOW_AT.toPx() }
        val ringSpan = with(density) { RING_SPAN.toPx() }
        val shown by animateFloatAsState(
            targetValue = if (offset.value <= -showAt) 1f else 0f,
            animationSpec = spring(stiffness = Spring.StiffnessMedium),
            label = "replyShown",
        )
        val full = offset.value <= -(showAt + ringSpan)
        val fill by animateFloatAsState(
            targetValue = if (full) 1f else 0f,
            animationSpec = if (full) spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium) else tween(120),
            label = "replyFill",
        )
        if (shown > 0f) {
            val pill = cs.surfaceContainerHighest
            val tint = cs.onSurfaceVariant
            Canvas(Modifier.matchParentSize()) {
                val travel = offset.value * if (outgoing) 0.5f else 1f
                val center = Offset(size.width + travel, size.height / 2f)
                val radius = 16.dp.toPx() * shown * (1f + POP * fill * (1f - fill) * 4f)
                drawCircle(pill.copy(alpha = 0.55f + 0.45f * fill.coerceIn(0f, 1f)), radius, center)
                val ring = ((-offset.value - showAt) / ringSpan).coerceIn(0f, 1f)
                if (fill < 1f && ring > 0f) {
                    val stroke = 2.dp.toPx()
                    val inner = radius - stroke / 2f
                    drawArc(
                        color = tint.copy(alpha = 0.6f * (1f - fill.coerceIn(0f, 1f))),
                        startAngle = -90f,
                        sweepAngle = 360f * ring,
                        useCenter = false,
                        topLeft = Offset(center.x - inner, center.y - inner),
                        size = Size(inner * 2f, inner * 2f),
                        style = Stroke(stroke),
                    )
                }
            }
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        translationX = size.width / 2f + offset.value * if (outgoing) 0.5f else 1f
                        scaleX = shown
                        scaleY = shown
                        alpha = shown.coerceIn(0f, 1f)
                    },
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.reply, color = tint, size = 18.dp)
            }
        }
    }
}

private const val CENTIMETRE_DP = 160f / 2.54f
private const val POP = 0.15f
private val SHOW_AT = 20.dp
private val RING_SPAN = 30.dp
