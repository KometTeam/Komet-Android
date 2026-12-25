package pw.komet.app.frontend.widgets

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Shader
import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import pw.komet.app.core.config.AppearanceConfig
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The original's `Spoiler`: what it covers is hidden under a field of drifting specks of [color]
 * and, once [revealed], uncovered by a circle that grows from where the finger went down (or the
 * middle) to the farthest corner. Only the covered part of the text needs particles.
 */
fun Modifier.spoiler(revealed: Boolean, color: Color): Modifier = composed {
    val density = LocalDensity.current
    val progress = remember { Animatable(if (revealed) 1f else 0f) }
    val touch = remember { SpoilerTouch() }
    var origin by remember { mutableStateOf<Offset?>(null) }
    val motion = AppearanceConfig.motion

    LaunchedEffect(revealed, motion) {
        val target = if (revealed) 1f else 0f
        if (progress.value == target) return@LaunchedEffect
        origin = touch.pointer
        touch.pointer = null
        val millis = touch.radiusDp?.let { (it * 3f).coerceIn(250f, 550f).roundToInt() } ?: 350
        touch.radiusDp = null
        if (motion) progress.animateTo(target, tween(millis, easing = EaseOut)) else progress.snapTo(target)
    }

    var inViewport by remember { mutableStateOf(false) }
    val hidden by LocalScreenHidden.current
    val covered by remember { derivedStateOf { progress.value < 1f } }
    var frameTime by remember { mutableLongStateOf(0L) }
    if (motion && inViewport && !hidden && covered) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(33)
                    frameTime = SystemClock.uptimeMillis()
                }
            }
        }
    }

    this
        .then(if (revealed) Modifier else Modifier.clearAndSetSemantics {})
        .onGloballyPositioned { inViewport = !it.boundsInWindow().isEmpty }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touch.pointer = down.position
                touch.radiusDp = farthestCorner(down.position, Size(size.width.toFloat(), size.height.toFloat())) / density.density
            }
        }
        .graphicsLayer()
        .drawWithCache {
            val field = ParticleField(size, density = this.density, color = color.toArgb())
            val circle = Path()
            onDrawWithContent {
                val shown = progress.value
                if (shown >= 1f || size.isEmpty()) {
                    drawContent()
                    return@onDrawWithContent
                }
                val time = frameTime
                val alpha = ((1f - shown) * 255).roundToInt()
                if (shown <= 0f) {
                    clipRect { drawIntoCanvas { field.draw(it.nativeCanvas, time, alpha) } }
                } else {
                    val center = origin ?: this.center
                    circle.reset()
                    circle.addOval(Rect(center, shown * farthestCorner(center, size)))
                    clipPath(circle) { this@onDrawWithContent.drawContent() }
                    clipRect {
                        clipPath(circle, ClipOp.Difference) { drawIntoCanvas { field.draw(it.nativeCanvas, time, alpha) } }
                    }
                }
            }
        }
}

private class SpoilerTouch {
    var pointer: Offset? = null
    var radiusDp: Float? = null
}

private fun farthestCorner(point: Offset, size: Size): Float =
    hypot(max(point.x, size.width - point.x), max(point.y, size.height - point.y))

/**
 * Bake the dots once. Each layer then drifts in a different direction, so a frame only shifts
 * six small repeating textures. The gutter copies keep dots that straddle a tile edge whole.
 */
private class ParticleField(private val size: Size, private val density: Float, color: Int) {
    private val width = size.width.roundToInt().coerceIn(1, (128 * density).roundToInt().coerceAtLeast(1))
    private val height = size.height.roundToInt().coerceIn(1, (128 * density).roundToInt().coerceAtLeast(1))
    private val layers = Array(6) { layer ->
        val tile = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tile)
        val level = layer % 3
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            alpha = (alpha * ALPHAS[level]).roundToInt()
        }
        val radius = (if (level == 0) 0.7f else 0.6f) * density
        val count = (width / density * (height / density) * 0.22f / 6).roundToInt()
        repeat(count) {
            val x = Random.nextFloat() * width
            val y = Random.nextFloat() * height
            val dx = if (x < radius) width else if (x > width - radius) -width else 0
            val dy = if (y < radius) height else if (y > height - radius) -height else 0
            canvas.drawCircle(x, y, radius, dot)
            if (dx != 0) canvas.drawCircle(x + dx, y, radius, dot)
            if (dy != 0) canvas.drawCircle(x, y + dy, radius, dot)
            if (dx != 0 && dy != 0) canvas.drawCircle(x + dx, y + dy, radius, dot)
        }
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }
    private var lastTime = 0L
    private var seconds = 0.0

    fun draw(canvas: Canvas, now: Long, alpha: Int) {
        if (lastTime != 0L) seconds += (now - lastTime).coerceIn(0L, 100L) / 1000.0
        lastTime = now
        for ((i, paint) in layers.withIndex()) {
            val dx = (seconds * VX[i] * density % width).toFloat()
            val dy = (seconds * VY[i] * density % height).toFloat()
            paint.alpha = alpha
            canvas.save()
            canvas.translate(dx, dy)
            canvas.drawRect(-dx, -dy, size.width - dx, size.height - dy, paint)
            canvas.restore()
        }
    }

    private companion object {
        val ALPHAS = floatArrayOf(0.3f, 0.6f, 1f)
        val VX = floatArrayOf(2.4f, -3.2f, 0.9f, -4.8f, 5.3f, -1.7f)
        val VY = floatArrayOf(1.8f, 0.8f, -4.1f, -2.6f, 3.2f, 5.8f)
    }
}
