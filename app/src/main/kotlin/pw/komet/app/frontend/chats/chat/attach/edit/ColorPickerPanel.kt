package pw.komet.app.frontend.chats.chat.attach.edit

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import pw.komet.app.frontend.chats.chat.attach.EditorDrawPanel
import kotlin.math.roundToInt

/**
 * The palette under the toolbar: a saturation/value square over the chosen hue and a hue
 * strip under it, a port of the original's `ColorPicker`.
 *
 * The hue is kept even where the colour has no saturation left to show it, so dragging back
 * out of white returns the hue the finger came in with.
 */
@Composable
internal fun ColorPickerPanel(color: Color, onChanged: (Color) -> Unit) {
    var hue by remember { mutableFloatStateOf(hueOf(color)) }
    var saturation by remember { mutableFloatStateOf(componentsOf(color)[1]) }
    var value by remember { mutableFloatStateOf(componentsOf(color)[2]) }
    val emit by rememberUpdatedState(onChanged)
    val hueColor = Color.hsv(hue, 1f, 1f)

    Column(
        Modifier
            .fillMaxWidth()
            .background(EditorDrawPanel)
            .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
    ) {
        var square by remember { mutableStateOf(IntSize.Zero) }
        Box(
            Modifier
                .fillMaxWidth()
                .height(132.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.horizontalGradient(listOf(Color.White, hueColor)))
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                .onSizeChanged { square = it }
                .pointerInput(Unit) {
                    detectTapGestures(onPress = { position ->
                        saturation = (position.x / size.width).coerceIn(0f, 1f)
                        value = (1f - position.y / size.height).coerceIn(0f, 1f)
                        emit(Color.hsv(hue, saturation, value))
                    })
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        saturation = (change.position.x / size.width).coerceIn(0f, 1f)
                        value = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                        emit(Color.hsv(hue, saturation, value))
                    }
                },
        ) {
            PickerThumb(
                color = Color.hsv(hue, saturation, value),
                x = saturation * square.width,
                y = (1f - value) * square.height,
            )
        }
        Spacer(Modifier.height(14.dp))
        var strip by remember { mutableStateOf(IntSize.Zero) }
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Brush.horizontalGradient(HueStrip))
                .onSizeChanged { strip = it }
                .pointerInput(Unit) {
                    detectTapGestures(onPress = { position ->
                        hue = (position.x / size.width).coerceIn(0f, 1f) * 360f
                        emit(Color.hsv(hue, saturation, value))
                    })
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        hue = (change.position.x / size.width).coerceIn(0f, 1f) * 360f
                        emit(Color.hsv(hue, saturation, value))
                    }
                },
        ) {
            PickerThumb(color = hueColor, x = hue / 360f * strip.width, y = strip.height / 2f)
        }
    }
}

@Composable
private fun PickerThumb(color: Color, x: Float, y: Float) {
    val radius = with(LocalDensity.current) { 9.dp.toPx() }
    Box(
        Modifier
            .offset { IntOffset((x - radius).roundToInt(), (y - radius).roundToInt()) }
            .size(18.dp)
            .shadow(3.dp, CircleShape)
            .background(color, CircleShape)
            .border(2.dp, Color.White, CircleShape),
    )
}

private fun componentsOf(color: Color): FloatArray =
    FloatArray(3).also { AndroidColor.colorToHSV(color.toArgb(), it) }

/** A colourless start still has to answer with a hue, or the strip would open on red by accident. */
private fun hueOf(color: Color): Float {
    val components = componentsOf(color)
    return if (components[1] == 0f) 0f else components[0]
}

private val HueStrip = listOf(
    Color(0xFFFF0000),
    Color(0xFFFFFF00),
    Color(0xFF00FF00),
    Color(0xFF00FFFF),
    Color(0xFF0000FF),
    Color(0xFFFF00FF),
    Color(0xFFFF0000),
)
