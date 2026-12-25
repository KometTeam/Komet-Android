package pw.komet.app.frontend.widgets

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.hypot

/**
 * The sent and read ticks, drawn rather than taken from the icon font (deviation from the
 * original's icons, Telegram's motion): the first tick strokes itself in when the message leaves,
 * the second follows it when the message is delivered or read, and the colour eases to [color]
 * meanwhile — the caller passes the theme's accent for "read". A state the row was composed in is
 * drawn at once, so history scrolling into view never animates; [strokeIn] asks for the first tick
 * to draw itself, for a message whose clock it replaces.
 */
@Composable
fun StatusTicks(double: Boolean, color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp, strokeIn: Boolean = false) {
    val first = remember { Animatable(if (strokeIn) 0f else 1f) }
    val second = remember { Animatable(if (double && !strokeIn) 1f else 0f) }
    LaunchedEffect(Unit) { if (first.value < 1f) first.animateTo(1f, tween(TICK_MILLIS, easing = FastOutSlowInEasing)) }
    LaunchedEffect(double) {
        val target = if (double) 1f else 0f
        if (second.value != target) second.animateTo(target, tween(TICK_MILLIS, easing = FastOutSlowInEasing))
    }
    val tint by animateColorAsState(color, tween(COLOR_MILLIS), label = "ticks")
    Canvas(modifier.size(size)) {
        val unit = this.size.width / BOX
        val stroke = STROKE_DP.dp.toPx()
        drawStroke(First, first.value, unit, stroke, tint)
        if (second.value > 0f) drawStroke(Second, second.value, unit, stroke, tint)
    }
}

private fun DrawScope.drawStroke(points: List<Offset>, progress: Float, unit: Float, stroke: Float, color: Color) {
    val lengths = points.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }
    var left = lengths.sum() * progress.coerceIn(0f, 1f)
    for (i in lengths.indices) {
        if (left <= 0f) break
        val a = points[i]
        val b = points[i + 1]
        val share = (left / lengths[i]).coerceAtMost(1f)
        val end = Offset(a.x + (b.x - a.x) * share, a.y + (b.y - a.y) * share)
        drawLine(color, Offset(a.x * unit, a.y * unit + vertical(unit)), Offset(end.x * unit, end.y * unit + vertical(unit)), stroke, StrokeCap.Round)
        left -= lengths[i]
    }
}

private fun DrawScope.vertical(unit: Float): Float = (size.height - BOX_HEIGHT * unit) / 2f

private const val BOX = 18f
private const val BOX_HEIGHT = 12f
private const val STROKE_DP = 1.6f
private const val TICK_MILLIS = 200
private const val COLOR_MILLIS = 250

private val First = listOf(Offset(1.5f, 6.5f), Offset(5f, 10f), Offset(11.5f, 2.5f))
private val Second = listOf(Offset(8.2f, 8.6f), Offset(9.6f, 10f), Offset(16.5f, 2.5f))
