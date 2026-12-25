package pw.komet.app.frontend.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

/**
 * Telegram's `MenuDrawable`: three 18 dp bars 5 dp apart, 2 dp thick, that fold into a back
 * arrow as [progress] goes from 0 to 1 — the whole icon turning half a turn, the middle bar
 * becoming the shaft, the outer two closing into the head. Opening turns it one way and closing
 * the other way back, as Telegram's `reverseAngle` does. [progress] is read in draw only.
 */
@Composable
fun MenuArrowIcon(progress: () -> Float, color: Color, modifier: Modifier = Modifier) {
    val turn = remember { TurnDirection() }
    Canvas(modifier.size(24.dp)) {
        val p = progress().coerceIn(0f, 1f)
        if (p >= 1f) turn.reverse = true else if (p <= 0f) turn.reverse = false
        val unit = 1.dp.toPx()
        val c = center
        fun at(x: Float, y: Float) = Offset(c.x + x * unit, c.y + y * unit)
        val stroke = 2.dp.toPx()
        rotate(degrees = (if (turn.reverse) -180f else 180f) * p, pivot = c) {
            val tip = at(8f, 0f)
            drawLine(color, lerp(at(-9f, 0f), at(-8f, 0f), p), lerp(at(9f, 0f), tip, p), stroke, StrokeCap.Round)
            drawLine(color, lerp(at(9f, -5f), tip, p), lerp(at(-9f, -5f), at(1.6f, -6.4f), p), stroke, StrokeCap.Round)
            drawLine(color, lerp(at(9f, 5f), tip, p), lerp(at(-9f, 5f), at(1.6f, 6.4f), p), stroke, StrokeCap.Round)
        }
    }
}

private class TurnDirection {
    var reverse = false
}
