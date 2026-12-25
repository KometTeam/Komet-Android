package pw.komet.app.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

private val RevealEasing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

class ThemeRevealController internal constructor(
    private val layer: androidx.compose.ui.graphics.layer.GraphicsLayer,
    private val scope: CoroutineScope,
) {
    var snapshot by mutableStateOf<ImageBitmap?>(null)
        private set
    var center by mutableStateOf(Offset.Zero)
        private set
    val progress = Animatable(0f)
    private var job: Job? = null

    fun trigger(atRoot: Offset, apply: () -> Unit) {
        job?.cancel()
        job = scope.launch {
            val bmp = try {
                layer.toImageBitmap()
            } catch (_: Throwable) {
                null
            }
            if (bmp == null) {
                apply()
                return@launch
            }
            center = atRoot
            progress.snapTo(0f)
            snapshot = bmp
            apply()
            withFrameNanos { }
            try {
                progress.animateTo(1f, tween(650, easing = RevealEasing))
            } finally {
                snapshot = null
            }
        }
    }
}

val LocalThemeReveal = staticCompositionLocalOf<ThemeRevealController?> { null }

@Composable
fun ThemeRevealHost(content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val controller = remember { ThemeRevealController(layer, scope) }

    CompositionLocalProvider(LocalThemeReveal provides controller) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    },
            ) {
                content()
            }

            val bmp = controller.snapshot
            if (bmp != null) {
                Canvas(Modifier.fillMaxSize()) {
                    val t = controller.progress.value
                    val radius = maxRadius(controller.center, size) * t
                    val alpha = 1f - (t * t * t * t)
                    val path = Path().apply {
                        addRect(Rect(Offset.Zero, size))
                        addOval(
                            Rect(
                                center = controller.center,
                                radius = radius,
                            ),
                        )
                        fillType = PathFillType.EvenOdd
                    }
                    clipPath(path) {
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            alpha = alpha,
                        )
                    }
                }
            }
        }
    }
}

private fun maxRadius(center: Offset, size: Size): Float {
    val dx = max(center.x, size.width - center.x)
    val dy = max(center.y, size.height - center.y)
    return hypot(dx, dy)
}
