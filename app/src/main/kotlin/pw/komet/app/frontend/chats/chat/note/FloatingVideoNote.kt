package pw.komet.app.frontend.chats.chat.note

import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import pw.komet.app.frontend.chats.chat.autoplay.coverTransform
import pw.komet.app.frontend.widgets.Haptics
import kotlin.math.abs

/**
 * The original's `FloatingVideoNoteLayer`: while a note plays and none of its bubbles shows
 * it — its chat was left, or (Telegram's, a deviation) the bubble scrolled away — it floats
 * over the app as a 96 dp circle with its progress ring. A tap pauses or plays it; it is
 * dragged anywhere, grows 6 % while held, and is let go to the nearer side — or the side it
 * was flung to — on a critically damped spring (stiffness 520), first resting at the bottom
 * right 96 dp above the bottom. Its place is kept for the process.
 *
 * Deviation: the original closes a note from its playback pill, which is not ported; here,
 * as Telegram's round-video picture-in-picture, the circle is closed by dragging or flinging it
 * more than half off the side of the screen.
 */
@Composable
fun FloatingVideoNote() {
    val context = LocalContext.current
    val playback = remember { VideoNotePlayback.shared(context) }
    val shown = playback.activeId != null && !playback.hasBubble
    val appear by animateFloatAsState(if (shown) 1f else 0f, tween(APPEAR_MILLIS), label = "floatingNote")
    if (!shown && appear == 0f) return

    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val insets = WindowInsets.safeDrawing
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val sizePx = with(density) { SIZE.toPx() }
    val edgePx = with(density) { EDGE.toPx() }
    val restGapPx = with(density) { REST_GAP.toPx() }
    val position = remember { Animatable(FloatingNotePlace.offset ?: Offset.Zero, Offset.VectorConverter) }
    var placed by remember { mutableStateOf(FloatingNotePlace.offset != null) }
    val snapFling = with(density) { SNAP_FLING.dp.toPx() }
    val dismissFling = with(density) { DISMISS_FLING.dp.toPx() }
    val lift = remember { Animatable(0f) }

    fun minX() = edgePx
    fun maxX() = maxOf(minX(), bounds.width - sizePx - edgePx)
    fun minY() = insets.getTop(density) + edgePx
    fun maxY() = maxOf(minY(), bounds.height - sizePx - insets.getBottom(density) - edgePx)
    fun resting() = Offset(maxX(), (bounds.height - sizePx - insets.getBottom(density) - restGapPx).coerceIn(minY(), maxY()))
    fun clampY(value: Offset) = Offset(value.x, value.y.coerceIn(minY(), maxY()))

    val current by rememberUpdatedState(playback)

    LaunchedEffect(bounds) {
        if (bounds == IntSize.Zero) return@LaunchedEffect
        if (!placed) {
            position.snapTo(resting())
            placed = true
        } else {
            position.snapTo(clampY(Offset(position.value.x.coerceIn(minX(), maxX()), position.value.y)))
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { bounds = it }) {
        if (bounds == IntSize.Zero || !placed) return@Box
        val velocity = remember { VelocityTracker() }
        Box(
            Modifier
                .graphicsLayer {
                    translationX = position.value.x
                    translationY = position.value.y
                    val scale = (0.6f + 0.4f * appear) * (1f + 0.06f * EaseOutCubic.transform(lift.value))
                    scaleX = scale
                    scaleY = scale
                    alpha = appear
                }
                .size(SIZE)
                .pointerInput(Unit) {
                    detectTapGestures {
                        Haptics.tap(view)
                        current.playPause()
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = {
                            velocity.resetTracking()
                            scope.launch { position.stop() }
                            scope.launch { lift.animateTo(1f, tween(LIFT_IN_MILLIS)) }
                            Haptics.tap(view)
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            velocity.addPosition(change.uptimeMillis, change.position)
                            scope.launch { position.snapTo(clampY(position.value + amount)) }
                        },
                        onDragEnd = {
                            val fling = velocity.calculateVelocity().let { Offset(it.x, it.y) }
                            scope.launch { lift.animateTo(0f, tween(LIFT_OUT_MILLIS)) }
                            val center = position.value.x + sizePx / 2f
                            val off = center < 0f || center > bounds.width ||
                                (abs(fling.x) > dismissFling && (position.value.x < minX() || position.value.x > maxX()))
                            scope.launch {
                                if (off) {
                                    val outside = if (center < bounds.width / 2f) -sizePx * 1.2f else bounds.width + sizePx * 0.2f
                                    position.animateTo(Offset(outside, position.value.y), tween(DISMISS_MILLIS))
                                    current.stop()
                                    position.snapTo(resting())
                                    FloatingNotePlace.offset = null
                                } else {
                                    val toRight = if (abs(fling.x) > snapFling) fling.x > 0f else center >= bounds.width / 2f
                                    val target = clampY(Offset(if (toRight) maxX() else minX(), position.value.y + fling.y * FLING_SECONDS))
                                    FloatingNotePlace.offset = target
                                    position.animateTo(target, spring(dampingRatio = 1f, stiffness = STIFFNESS), fling)
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { lift.animateTo(0f, tween(LIFT_OUT_MILLIS)) }
                        },
                    )
                },
        ) {
            val video by rememberUpdatedState(playback.videoSize)
            Box(Modifier.fillMaxSize().padding(RING).clip(CircleShape).background(cs.surfaceContainerHighest)) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).also { textureView ->
                            textureView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                                textureView.setTransform(coverTransform(textureView.width, textureView.height, video))
                            }
                            playback.attachFloating(textureView)
                        }
                    },
                    update = { textureView -> textureView.setTransform(coverTransform(textureView.width, textureView.height, video)) },
                    onRelease = playback::detachFloating,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val ringColor = cs.onSurface
            Canvas(Modifier.fillMaxSize()) {
                val stroke = RING.toPx()
                val inset = stroke / 2f
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(ringColor.copy(alpha = 0.25f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                val progress = playback.progress
                if (progress > 0f) {
                    drawArc(ringColor, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
        }
    }
}

/** Where the circle was last let go, for the life of the process — the original's `_remembered`. */
private object FloatingNotePlace {
    var offset: Offset? = null
}

private val SIZE = 96.dp
private val RING = 3.dp
private val EDGE = 12.dp
private val REST_GAP = 96.dp
private const val STIFFNESS = 520f
private const val FLING_SECONDS = 0.09f
private const val SNAP_FLING = 320f
private const val DISMISS_FLING = 1500f
private const val APPEAR_MILLIS = 200
private const val LIFT_IN_MILLIS = 160
private const val LIFT_OUT_MILLIS = 220
private const val DISMISS_MILLIS = 180
