package pw.komet.app.frontend.widgets

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import pw.komet.app.core.config.AppearanceConfig

private const val MinuteMillis = 1_500L
private const val HourMillis = 3 * MinuteMillis

@Composable
internal fun DeliveryStatusIcon(
    sending: Boolean,
    double: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
) {
    var sawClock by remember { mutableStateOf(false) }
    if (sending) {
        SideEffect { sawClock = true }
        SendingClock(color, modifier.size(size))
    } else {
        StatusTicks(double, color, modifier, size, strokeIn = sawClock)
    }
}

@Composable
private fun SendingClock(color: Color, modifier: Modifier) {
    var elapsed by remember { mutableLongStateOf(0L) }
    if (AppearanceConfig.motion && !LocalScreenHidden.current.value) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val origin = withInfiniteAnimationFrameMillis { it } - elapsed
                while (isActive) {
                    withInfiniteAnimationFrameMillis { elapsed = (it - origin) % HourMillis }
                }
            }
        }
    }
    Spacer(
        modifier
            .graphicsLayer()
            .drawWithCache {
                val rim = Stroke(width = 1.dp.toPx())
                val radius = (12.dp.toPx() - rim.width) / 2f
                val minute = Offset(0f, -3.dp.toPx())
                val hour = Offset(2.3.dp.toPx(), 0f)
                onDrawBehind {
                    val time = elapsed
                    drawCircle(color, radius, style = rim)
                    rotate(360f * time / MinuteMillis) {
                        drawLine(color, center, center + minute, rim.width, StrokeCap.Round)
                    }
                    rotate(360f * time / HourMillis) {
                        drawLine(color, center, center + hour, rim.width, StrokeCap.Round)
                    }
                }
            },
    )
}
