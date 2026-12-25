package pw.komet.app.frontend.chats.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.util.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

/**
 * A sent text on its way from the input field into its bubble — Telegram's
 * `TextMessageEnterTransition`. The real row stays hidden in the list while a copy of it is
 * drawn above the list and the composer, which the list's own clipping would otherwise cut
 * off: it starts where the field was and settles where the row is, over 250 ms, vertically on
 * `ChatListItemAnimator`'s curve and sideways on ease-out after ease-out-quint. The copy draws
 * no bubble of its own: the bubble grows out of the field instead — its bounds from the
 * field's to the bubble's (the sides on the sideways curve, top and bottom on the list's, the
 * right edge 4 dp wide of the bubble's until it lands) and its colour from the composer's to
 * the bubble's over the first 40%, in the bubble's own shape. [identity] is the list row it
 * lands on.
 */
@Stable
internal class SendFlight(val identity: String, val from: Rect) {
    val progress = Animatable(0f)
    var item by mutableStateOf<MessageItem?>(null)
    var row by mutableStateOf(Rect.Zero)
    var bubble by mutableStateOf(Rect.Zero)

    val measured: Boolean get() = item != null && row != Rect.Zero && bubble != Rect.Zero

    suspend fun fly() {
        progress.animateTo(1f, tween(MILLIS, easing = ListItemEasing))
    }

    companion object {
        const val MILLIS = 250
    }
}

/**
 * The copy of the landing row, drawn in the chat screen's own coordinates at [origin]. [fill]
 * is the bubble's shape and colour, null for a message drawn with no bubble, which then flies
 * as it is; [bubble] draws the row, without its fill when [fill] is given.
 */
@Composable
internal fun SendFlightLayer(
    flight: SendFlight,
    origin: Rect,
    fieldColor: Color,
    fill: (MessageItem) -> Pair<Shape, Color>?,
    bubble: @Composable (MessageItem, drawFill: Boolean) -> Unit,
) {
    val item = flight.item ?: return
    if (!flight.measured) return
    val width = with(LocalDensity.current) { flight.row.width.toDp() }
    val look = fill(item)
    if (look != null) {
        val (shape, color) = look
        Spacer(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val p = flight.progress.value
                    val sideways = SidewaysEasing.transform(p)
                    val from = flight.from
                    val to = flight.bubble
                    val left = lerp(from.left, to.left, sideways) - origin.left
                    val right = to.right + 4.dp.toPx() * (1f - sideways) - origin.left
                    val top = lerp(from.top, to.top, p) - origin.top
                    val bottom = lerp(from.bottom, to.bottom, p) - origin.top
                    if (right <= left || bottom <= top) return@drawBehind
                    val outline = shape.createOutline(Size(right - left, bottom - top), layoutDirection, this)
                    translate(left, top) {
                        drawOutline(outline, lerp(fieldColor, color, if (p > 0.4f) 1f else p / 0.4f))
                    }
                },
        )
    }
    Box(
        Modifier
            .offset { IntOffset((flight.row.left - origin.left).roundToInt(), (flight.row.top - origin.top).roundToInt()) }
            .width(width)
            .graphicsLayer {
                val p = flight.progress.value
                val sideways = SidewaysEasing.transform(p)
                translationX = (flight.from.left - flight.bubble.left) * (1f - sideways)
                translationY = (flight.from.top - flight.bubble.top) * (1f - p)
                if (look == null) alpha = if (p > 0.4f) 1f else p / 0.4f
            },
    ) { bubble(item, look == null) }
}

/** `ChatListItemAnimator.DEFAULT_INTERPOLATOR`: how Telegram moves list rows and the flight. */
internal val ListItemEasing = CubicBezierEasing(0.19919473f, 0.010644531f, 0.27920937f, 0.9102539f)
private val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
private val SidewaysEasing = Easing { t ->
    val left = 1f - t
    EaseOut.transform(1f - left * left * left * left * left)
}
