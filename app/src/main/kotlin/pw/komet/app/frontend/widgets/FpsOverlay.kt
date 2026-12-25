package pw.komet.app.frontend.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private const val MaxSamples = 90
private const val MinUiRefreshNanos = 160_000_000L

@Composable
fun FpsOverlay(modifier: Modifier = Modifier) {
    var fps by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        val samples = LongArray(MaxSamples)
        var count = 0
        var head = 0
        var previous = 0L
        var lastUi = 0L
        while (true) {
            withFrameNanos { now ->
                if (previous != 0L) {
                    val delta = now - previous
                    if (delta > 0L) {
                        samples[head] = delta
                        head = (head + 1) % MaxSamples
                        if (count < MaxSamples) count++
                    }
                }
                previous = now
                if (count > 0 && now - lastUi >= MinUiRefreshNanos) {
                    lastUi = now
                    var sum = 0L
                    for (i in 0 until count) sum += samples[i]
                    val avg = sum.toDouble() / count
                    fps = if (avg > 0) (1_000_000_000.0 / avg).coerceIn(0.0, 999.0).toFloat() else 0f
                }
            }
        }
    }

    val density = LocalDensity.current
    BoxWithConstraints(modifier.statusBarsPadding()) {
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        var badgeSize by remember { mutableStateOf(IntSize.Zero) }
        var placed by remember { mutableStateOf(false) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }

        val startInset = with(density) { 8.dp.toPx() }

        fun clamp() {
            offsetX = offsetX.coerceIn(0f, (maxW - badgeSize.width).coerceAtLeast(0f))
            offsetY = offsetY.coerceIn(0f, (maxH - badgeSize.height).coerceAtLeast(0f))
        }

        val color = when {
            fps >= 55f -> Color(0xFFB8F5C6)
            fps >= 30f -> Color(0xFFFFE082)
            else -> Color(0xFFFFAB91)
        }

        Text(
            text = "${fps.roundToInt()} FPS",
            color = color,
            fontSize = 13.sp,
            fontWeight = FontWeight.W600,
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .onSizeChanged { size ->
                    badgeSize = size
                    if (!placed && size.width > 0) {
                        placed = true
                        offsetX = (maxW - size.width - startInset).coerceAtLeast(0f)
                        offsetY = startInset
                    } else {
                        clamp()
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        offsetX += drag.x
                        offsetY += drag.y
                        clamp()
                    }
                }
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xCC000000))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}
