package pw.komet.app.frontend.widgets

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import pw.komet.app.R
import kotlin.math.ceil

/**
 * An action that takes effect only once its undo window runs out — the original's
 * `showUndoNotification`. A second one commits the first; so does the app leaving the screen.
 */
class PendingUndo internal constructor(
    val id: Long,
    val message: String,
    private val onCommit: () -> Unit,
    private val onUndo: () -> Unit,
) {
    private var settled = false

    internal fun commit(): Boolean {
        if (settled) return false
        settled = true
        onCommit()
        return true
    }

    internal fun undo(): Boolean {
        if (settled) return false
        settled = true
        onUndo()
        return true
    }
}

fun interface ShowUndo {
    operator fun invoke(message: String, onCommit: () -> Unit, onUndo: () -> Unit)
}

val LocalShowUndo = staticCompositionLocalOf { ShowUndo { _, commit, _ -> commit() } }

private const val UNDO_WINDOW_MILLIS = 5_000
private const val APPEAR_MILLIS = 220
private val EaseOutCubic = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)
private val EaseInCubic = CubicBezierEasing(0.55f, 0.055f, 0.675f, 0.19f)

@Composable
internal fun UndoToast(pending: PendingUndo, onGone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val appear = remember(pending.id) { Animatable(0f) }
    val countdown = remember(pending.id) { Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val gone by rememberUpdatedState(onGone)
    val slide = with(LocalDensity.current) { 24.dp.toPx() }

    fun dismiss(settle: () -> Boolean) {
        if (!settle()) return
        scope.launch {
            countdown.stop()
            appear.animateTo(0f, tween(APPEAR_MILLIS, easing = EaseInCubic))
            gone()
        }
    }

    LaunchedEffect(pending.id) {
        launch { appear.animateTo(1f, tween(APPEAR_MILLIS, easing = EaseOutCubic)) }
        countdown.animateTo(1f, tween(UNDO_WINDOW_MILLIS, easing = LinearEasing))
        dismiss(pending::commit)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, pending.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) dismiss(pending::commit)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    Surface(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * slide
            },
        color = cs.surfaceContainerHighest,
        shape = RoundedCornerShape(18.dp),
        shadowElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CountdownRing(progress = { countdown.value }, color = cs.onSurface)
            Spacer(Modifier.size(14.dp))
            Text(
                text = pending.message,
                modifier = Modifier.weight(1f),
                color = cs.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.W500,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.size(4.dp))
            UndoButton(stringResource(R.string.undo_continue), FontWeight.W500) { dismiss(pending::commit) }
            UndoButton(stringResource(R.string.undo_action), FontWeight.W700) { dismiss(pending::undo) }
        }
    }
}

@Composable
private fun UndoButton(label: String, weight: FontWeight, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 14.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Text(label, fontSize = 15.sp, fontWeight = weight)
    }
}

@Composable
private fun CountdownRing(progress: () -> Float, color: androidx.compose.ui.graphics.Color) {
    val seconds = maxOf(ceil((1f - progress()) * UNDO_WINDOW_MILLIS / 1000f).toInt(), 1)
    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(28.dp)) {
            val stroke = 2.2.dp.toPx()
            val remaining = 1f - progress()
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = -360f * remaining,
                useCenter = false,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        AnimatedContent(
            targetState = seconds,
            transitionSpec = {
                (fadeIn(tween(200)) + scaleIn(tween(200))) togetherWith (fadeOut(tween(200)) + scaleOut(tween(200)))
            },
            label = "undoSeconds",
        ) { value ->
            Text("$value", color = color, fontSize = 12.sp, fontWeight = FontWeight.W600)
        }
    }
}
