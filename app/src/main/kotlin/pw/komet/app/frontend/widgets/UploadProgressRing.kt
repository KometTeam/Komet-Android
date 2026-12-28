package pw.komet.app.frontend.widgets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * The ring a media wears while it goes up, after Telegram's `RadialProgress2` over
 * `MediaActionDrawable` rather than the original's: a 44dp disc of black at 40% over an undimmed
 * picture, a 3dp arc inset by 4dp that never stops turning (a turn per 2.5 s, from 112°) and is
 * never shorter than 4°, so a file the server has not sized yet still shows life. Progress
 * eases forward over 200 ms and jumps back at once. A [cancellable] ring carries the cross —
 * two 14dp strokes — and a tap there stops the send.
 */
@Composable
fun UploadProgressRing(
    fraction: Float,
    modifier: Modifier = Modifier,
    cancellable: Boolean = false,
) {
    val shown = remember { Animatable(fraction.coerceIn(0f, 1f)) }
    LaunchedEffect(fraction) {
        val target = fraction.coerceIn(0f, 1f)
        if (target < shown.value) shown.snapTo(target) else shown.animateTo(target, tween(PROGRESS_MILLIS, easing = Decelerate))
    }
    val turn by rememberInfiniteTransition(label = "upload").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(TURN_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "turn",
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(DISC)) {
            drawCircle(Disc)
            val stroke = 3.dp.toPx()
            val inset = 4.dp.toPx()
            drawArc(
                color = Color.White,
                startAngle = START_ANGLE + turn,
                sweepAngle = maxOf(MIN_SWEEP, 360f * shown.value),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (cancellable) {
                val half = 7.dp.toPx()
                val c = center
                drawLine(Color.White, Offset(c.x - half, c.y - half), Offset(c.x + half, c.y + half), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(c.x + half, c.y - half), Offset(c.x - half, c.y + half), stroke, StrokeCap.Round)
            }
        }
    }
}

/**
 * [UploadProgressRing] while [fraction] is not null, coming and going the way Telegram's
 * icon does between none and cancel — 220 ms, growing from nothing and shrinking back — so a
 * finished send does not snap the ring off the picture.
 */
@Composable
fun UploadProgressOverlay(
    fraction: Float?,
    modifier: Modifier = Modifier,
    cancellable: Boolean = false,
) {
    var last by remember { mutableFloatStateOf(fraction ?: 0f) }
    if (fraction != null) last = fraction
    Box(modifier, contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = fraction != null,
            enter = fadeIn(tween(SWAP_MILLIS)) + scaleIn(tween(SWAP_MILLIS), initialScale = 0f),
            exit = fadeOut(tween(SWAP_MILLIS)) + scaleOut(tween(SWAP_MILLIS), targetScale = 0f),
        ) {
            UploadProgressRing(last, cancellable = cancellable && fraction != null)
        }
    }
}

/** An album reports one fraction per file; a tile past the end of that list is not moving. */
fun List<Float>.slot(index: Int): Float = getOrElse(index) { 0f }

/** Android's `DecelerateInterpolator`, which Telegram eases its progress with. */
private val Decelerate = Easing { 1f - (1f - it) * (1f - it) }
private val Disc = Color(0x66000000)
private val DISC = 44.dp
private const val START_ANGLE = 112f
private const val MIN_SWEEP = 4f
private const val TURN_MILLIS = 2500
private const val PROGRESS_MILLIS = 200
private const val SWAP_MILLIS = 220
