package pw.komet.app.frontend.widgets

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The original's `ColorWheelPicker`: hue round a wheel and saturation out from its centre, and a
 * bar beside it for brightness down to [minBrightness]. Both take the finger at once and keep it,
 * so a drag inside a scrolling list moves the colour and not the list.
 */
@Composable
fun ColorWheelPicker(color: Color, onChanged: (Color) -> Unit, modifier: Modifier = Modifier, minBrightness: Float = 0f) {
    val picker = remember { WheelSelection(color) }
    SideEffect { picker.sync(color) }
    val currentOnChanged by rememberUpdatedState(onChanged)
    fun emit(chroma: Offset, value: Float) {
        picker.chroma = chroma
        picker.brightness = value
        val out = hsvColor(chroma.x, chroma.y, value)
        picker.emitted = out
        currentOnChanged(out)
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val barWidth = 28.dp
        val spacing = 16.dp
        val wheel = min(260f, (maxWidth - barWidth - spacing).value).dp
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Spacer(
                Modifier
                    .size(wheel)
                    .drawWithContent {
                        drawContent()
                        val radius = size.width / 2f
                        drawWheelThumb(picker.chroma, Offset(radius, radius), radius)
                    }
                    .graphicsLayer()
                    .drawWithCache {
                        val radius = size.width / 2f
                        val centre = Offset(radius, radius)
                        val hues = (0..360 step 30).map { hsvColor((it % 360).toFloat(), 1f, 1f) }
                        val hueBrush = Brush.sweepGradient(hues, centre)
                        val saturationBrush = Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), centre, radius)
                        onDrawBehind {
                            drawCircle(hueBrush, radius, centre)
                            drawCircle(saturationBrush, radius, centre)
                        }
                    }
                    .pointerInput(Unit) {
                        fun at(position: Offset) {
                            val radius = size.width / 2f
                            val dx = position.x - radius
                            val dy = position.y - radius
                            val saturation = (sqrt(dx * dx + dy * dy) / radius).coerceIn(0f, 1f)
                            var hue = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
                            if (hue < 0f) hue += 360f
                            emit(Offset(hue, saturation), picker.brightness)
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            at(down.position)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                at(change.position)
                            }
                        }
                    },
            )
            Spacer(Modifier.width(spacing))
            Spacer(
                Modifier
                    .size(barWidth, wheel)
                    .drawWithCache {
                        val chroma = picker.chroma
                        val brush = Brush.verticalGradient(
                            listOf(hsvColor(chroma.x, chroma.y, 1f), hsvColor(chroma.x, chroma.y, minBrightness)),
                        )
                        onDrawBehind { drawBrightness(chroma, picker.brightness, minBrightness, brush) }
                    }
                    .pointerInput(minBrightness) {
                        fun at(y: Float) {
                            val fraction = (y / size.height).coerceIn(0f, 1f)
                            emit(picker.chroma, 1f - fraction * (1f - minBrightness))
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            at(down.position.y)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                at(change.position.y)
                            }
                        }
                    },
            )
        }
    }
}

private class WheelSelection(initial: Color) {
    var chroma by mutableStateOf(Offset.Zero)
    var brightness by mutableFloatStateOf(1f)
    var emitted: Color = Color.Unspecified

    init { sync(initial) }

    fun sync(color: Color) {
        if (color == emitted) return
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(color.toArgb(), hsv)
        chroma = Offset(hsv[0], hsv[1])
        brightness = hsv[2]
        emitted = color
    }
}

private fun hsvColor(h: Float, s: Float, v: Float): Color = Color(AndroidColor.HSVToColor(floatArrayOf(h, s, v)))

private fun DrawScope.drawWheelThumb(chroma: Offset, centre: Offset, radius: Float) {
    val angle = Math.toRadians(chroma.x.toDouble())
    val thumb = Offset(centre.x + chroma.y * radius * cos(angle).toFloat(), centre.y + chroma.y * radius * sin(angle).toFloat())
    drawCircle(Color.Black.copy(alpha = 0.25f), 14.dp.toPx(), thumb.copy(y = thumb.y + 1.dp.toPx()))
    drawCircle(Color.White, 13.dp.toPx(), thumb)
    drawCircle(hsvColor(chroma.x, chroma.y, 1f), 10.dp.toPx(), thumb)
}

private fun DrawScope.drawBrightness(chroma: Offset, value: Float, minBrightness: Float, brush: Brush) {
    drawRoundRect(
        brush,
        cornerRadius = CornerRadius(size.width / 2f),
    )
    val fraction = ((1f - value) / (1f - minBrightness)).coerceIn(0f, 1f)
    val thumb = Offset(size.width / 2f, fraction * size.height)
    drawCircle(Color.Black.copy(alpha = 0.25f), 13.dp.toPx(), thumb.copy(y = thumb.y + 1.dp.toPx()))
    drawCircle(Color.White, 12.dp.toPx(), thumb)
    drawCircle(hsvColor(chroma.x, chroma.y, value), 9.dp.toPx(), thumb)
}
