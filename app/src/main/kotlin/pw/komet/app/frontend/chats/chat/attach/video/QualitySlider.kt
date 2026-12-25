package pw.komet.app.frontend.chats.chat.attach.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The original's `_QualitySlider`: a track of dots, one per quality step, the picked one under
 * a larger knob; a tap or a drag snaps to the nearest step.
 */
@Composable
internal fun QualitySlider(count: Int, index: Int, inset: Dp, accent: Color, onChange: (Int) -> Unit) {
    val current by rememberUpdatedState(index)
    val emit by rememberUpdatedState(onChange)
    val insetPx = with(LocalDensity.current) { inset.toPx() }
    fun pick(x: Float, width: Float) {
        if (count <= 1) return
        val span = max(1f, width - insetPx * 2f)
        val next = (((x - insetPx) / span).coerceIn(0f, 1f) * (count - 1)).roundToInt()
        if (next != current) emit(next)
    }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .pointerInput(count, insetPx) { detectTapGestures(onPress = { pick(it.x, size.width.toFloat()) }) }
            .pointerInput(count, insetPx) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    pick(change.position.x, size.width.toFloat())
                }
            },
    ) {
        val y = size.height / 2f
        val left = insetPx
        val right = size.width - insetPx
        val track = 3.dp.toPx()
        drawLine(Color.White.copy(alpha = 0.24f), Offset(left, y), Offset(right, y), track, StrokeCap.Round)
        val step = if (count <= 1) 0f else (right - left) / (count - 1)
        val active = left + step * index
        drawLine(accent, Offset(left, y), Offset(active, y), track, StrokeCap.Round)
        repeat(count) { dot ->
            drawCircle(
                color = if (dot <= index) accent else Color.White.copy(alpha = 0.38f),
                radius = 4.dp.toPx(),
                center = Offset(left + step * dot, y),
            )
        }
        drawCircle(accent, radius = 9.dp.toPx(), center = Offset(active, y))
    }
}

/** The track's ends keep clear of the back-gesture edges, the original's `insetFor`. */
@Composable
internal fun qualityInset(): Dp = with(LocalDensity.current) {
    val gestures = WindowInsets.systemGestures
    val direction = LocalLayoutDirection.current
    val edge = max(gestures.getLeft(this, direction), gestures.getRight(this, direction))
    maxOf(16.dp, edge.toDp() + 8.dp)
}
