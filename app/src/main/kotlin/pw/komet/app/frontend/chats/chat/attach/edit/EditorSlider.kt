package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The slider the editors use: a white track and a round thumb, the shape the original gives
 * its `SliderTheme`. Material's own slider carries a pill thumb and a much taller track, and
 * six of them in a column would not be the panel the original draws.
 */
@Composable
internal fun EditorSlider(
    value: Float,
    minimum: Float,
    maximum: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 2.dp,
    thumbRadius: Dp = 7.dp,
    height: Dp = 36.dp,
    inactiveColor: Color = Color.White.copy(alpha = 0.24f),
    onChangeEnd: ((Float) -> Unit)? = null,
) {
    val live by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val end by rememberUpdatedState(onChangeEnd)
    var last by remember { mutableFloatStateOf(value) }
    Canvas(
        modifier
            .height(height)
            .pointerInput(minimum, maximum) {
                detectTapGestures {
                    val at = valueAt(it.x, size.width.toFloat(), thumbRadiusPx(thumbRadius), minimum, maximum)
                    change(at)
                    end?.invoke(at)
                }
            }
            .pointerInput(minimum, maximum) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        last = valueAt(it.x, size.width.toFloat(), thumbRadiusPx(thumbRadius), minimum, maximum)
                        change(last)
                    },
                    onDragEnd = { end?.invoke(last) },
                    onDragCancel = { end?.invoke(last) },
                ) { pointer, _ ->
                    pointer.consume()
                    last = valueAt(pointer.position.x, size.width.toFloat(), thumbRadiusPx(thumbRadius), minimum, maximum)
                    change(last)
                }
            },
    ) {
        val radius = thumbRadius.toPx()
        val track = trackHeight.toPx()
        val usable = (size.width - radius * 2f).coerceAtLeast(1f)
        val fraction = ((live - minimum) / (maximum - minimum)).coerceIn(0f, 1f)
        val thumbX = radius + usable * fraction
        val top = (size.height - track) / 2f
        drawRoundedTrack(radius, size.width - radius, top, track, inactiveColor)
        drawRoundedTrack(radius, thumbX, top, track, Color.White)
        drawCircle(Color.White, radius, Offset(thumbX, size.height / 2f))
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRoundedTrack(
    from: Float,
    to: Float,
    top: Float,
    height: Float,
    color: Color,
) {
    if (to <= from) return
    drawRect(color, Offset(from, top), Size(to - from, height))
}

private fun androidx.compose.ui.unit.Density.thumbRadiusPx(radius: Dp): Float = radius.toPx()

private fun valueAt(x: Float, width: Float, radius: Float, minimum: Float, maximum: Float): Float {
    val usable = (width - radius * 2f).coerceAtLeast(1f)
    val fraction = ((x - radius) / usable).coerceIn(0f, 1f)
    return minimum + (maximum - minimum) * fraction
}
