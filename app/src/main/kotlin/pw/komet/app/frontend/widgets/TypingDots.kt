package pw.komet.app.frontend.widgets

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Telegram's `TypingDotsDrawable`: three dots 6dp apart that each swell from 1.33dp to 2.33dp
 * over 320 ms and settle back over the next 320 ms, decelerating both ways, on an 800 ms beat,
 * the second and third 150 ms and 300 ms behind the first. Drawn before the "typing" text.
 */
@Composable
fun TypingDots(color: Color, modifier: Modifier = Modifier, height: Dp = 14.dp) {
    if (LocalScreenHidden.current.value) {
        Canvas(modifier.size(width = 18.dp, height = height)) {
            val y = size.height / 2f
            for (dot in 0 until 3) drawCircle(color, BASE.dp.toPx(), Offset((3 + dot * 6).dp.toPx(), y))
        }
        return
    }
    val clock by rememberInfiniteTransition(label = "typing").animateFloat(
        initialValue = 0f,
        targetValue = PERIOD,
        animationSpec = infiniteRepeatable(tween(PERIOD.toInt(), easing = LinearEasing), RepeatMode.Restart),
        label = "typingClock",
    )
    Canvas(modifier.size(width = 18.dp, height = height)) {
        val y = size.height / 2f
        for (dot in 0 until 3) {
            val radius = dotRadius((clock - dot * LAG + PERIOD) % PERIOD)
            drawCircle(color, radius.dp.toPx(), Offset((3 + dot * 6).dp.toPx(), y))
        }
    }
}

private fun dotRadius(time: Float): Float = when {
    time <= SWELL -> BASE + decelerate(time / SWELL)
    time <= SWELL * 2 -> BASE + (1f - decelerate((time - SWELL) / SWELL))
    else -> BASE
}

private fun decelerate(t: Float): Float = 1f - (1f - t) * (1f - t)

private const val PERIOD = 800f
private const val SWELL = 320f
private const val LAG = 150f
private const val BASE = 1.33f
