package pw.komet.app.frontend.chats.chat

import androidx.compose.runtime.remember
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.graphics.shapes.toPath
import androidx.graphics.shapes.star
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.CornerRounding
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pw.komet.app.frontend.chats.chat.note.VideoNoteController
import pw.komet.app.frontend.chats.chat.voice.VoiceRecordController
import pw.komet.app.frontend.widgets.ComposerAction
import pw.komet.app.frontend.widgets.ComposerMorphIcon
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * The send / mic / camera button at the end of the composer, with the recording dressing of
 * the original's `_recordingButtonVisual`: while the finger holds a recording the button
 * grows — and swells with a voice — over a red glow, and a lock chip rises above it. Once
 * locked, the dressing fades and the button becomes a send button that finishes the
 * recording. The icon morphs between mic, camera and send as the original's does.
 *
 * One gesture handler serves every mode, because which one applies is only known at the
 * moment of the press: with text a tap sends and a long press schedules; without, a tap
 * switches between voice and round notes, and a long press records whichever is chosen.
 */
@Composable
internal fun ComposerActionButton(
    hasText: Boolean,
    voice: VoiceRecordController,
    note: VideoNoteController,
    onSend: () -> Unit,
    onSchedule: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val held: ComposerRecording = if (note.isRecording) note else voice
    val recording = held.isRecording
    val locked = held.locked
    val sendMode = hasText || locked
    val active by animateFloatAsState(
        targetValue = if (recording && !locked) 1f else 0f,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "recording",
    )
    val swell by animateFloatAsState(
        targetValue = if (active <= 0.001f) 0f else voice.amplitude,
        animationSpec = tween(110),
        label = "swell",
    )
    val fillColor by animateColorAsState(
        targetValue = if (recording) cs.error else cs.primary,
        animationSpec = tween(220),
        label = "fill",
    )
    val iconColor by animateColorAsState(
        targetValue = if (recording) cs.onError else cs.onPrimary,
        animationSpec = tween(220),
        label = "icon",
    )
    val shape = remember { ButtonShapeMorph() }
    val target = when {
        recording -> ButtonForm.Round
        sendMode -> ButtonForm.Cookie
        else -> ButtonForm.Square
    }
    LaunchedEffect(target) { shape.moveTo(target) }

    val mode by rememberUpdatedState(
        when {
            hasText -> PressMode.Text
            locked -> PressMode.Locked
            else -> PressMode.Record
        },
    )
    val chosen by rememberUpdatedState<ComposerRecording>(if (note.videoMode) note else voice)
    val finishing by rememberUpdatedState(held)
    val currentOnSend by rememberUpdatedState(onSend)
    val currentOnSchedule by rememberUpdatedState(onSchedule)

    Box(
        modifier = Modifier
            .size(ButtonSize)
            .drawBehind {
                val glow = (active * (88f + swell * 76f)).dp.toPx()
                if (glow > 0f) {
                    drawCircle(
                        color = cs.error.copy(alpha = active * (0.16f + swell * 0.12f)),
                        radius = glow / 2,
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        LockChip(reveal = active, lock = held.lockDrag)
        Box(
            modifier = Modifier
                .size(ButtonSize)
                .graphicsLayer {
                    val scale = 1f + active * 0.14f + active * swell * 0.24f
                    scaleX = scale
                    scaleY = scale
                }
                .drawBehind { shape.draw(this, fillColor) }
                .pointerInput(voice, note) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val press = mode
                        val holdMillis = viewConfiguration.longPressTimeoutMillis
                        val warming = press == PressMode.Record && note.videoMode
                        var released = awaitReleaseBefore(down.id, if (warming) minOf(WarmUpMillis, holdMillis) else holdMillis)
                        if (warming && released == null && holdMillis > WarmUpMillis) {
                            note.prepare()
                            released = awaitReleaseBefore(down.id, holdMillis - WarmUpMillis)
                        }
                        if (warming && released != null) note.relax()
                        when {
                            released == true -> when (press) {
                                PressMode.Text -> currentOnSend()
                                PressMode.Locked -> finishing.stop(cancel = false)
                                PressMode.Record -> note.toggleMode()
                            }
                            released == false -> Unit
                            press == PressMode.Text -> {
                                currentOnSchedule()
                                awaitRelease(down.id) {}
                            }
                            press == PressMode.Record -> {
                                val target = chosen
                                val origin = currentEvent.changes.firstOrNull { it.id == down.id }?.position
                                    ?: down.position
                                target.start()
                                awaitRelease(down.id) { position ->
                                    val moved = position - origin
                                    target.handleDrag(Offset(moved.x.toDp().value, moved.y.toDp().value))
                                }
                                target.handleEnd()
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            ComposerMorphIcon(
                action = when {
                    sendMode -> ComposerAction.Send
                    note.videoMode -> ComposerAction.Videocam
                    else -> ComposerAction.Mic
                },
                color = iconColor,
            )
        }
    }
}

private enum class PressMode { Text, Record, Locked }

private const val WarmUpMillis = 150L

/**
 * True when the finger lifted within [timeoutMillis] — a tap; false when the gesture was
 * taken away; null when it is still down — a long press.
 */
private suspend fun AwaitPointerEventScope.awaitReleaseBefore(id: PointerId, timeoutMillis: Long): Boolean? {
    var outcome: Boolean? = null
    withTimeoutOrNull(timeoutMillis) {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == id }
            if (change == null || change.isConsumed) {
                outcome = false
                return@withTimeoutOrNull
            }
            if (!change.pressed) {
                outcome = true
                return@withTimeoutOrNull
            }
        }
    }
    return outcome
}

/** Follows the finger until it lifts or the gesture is taken away, reporting where it is. */
private suspend fun AwaitPointerEventScope.awaitRelease(id: PointerId, onMove: (Offset) -> Unit) {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return
        if (!change.pressed) return
        change.consume()
        onMove(change.position)
    }
}

/**
 * The chip over the button while a recording is held: the lock and an arrow saying which
 * way to slide. It comes forward as the finger rises, sinking 12 dp towards it, and the
 * lock turns to the accent colour near the threshold.
 */
@Composable
private fun BoxScope.LockChip(reveal: Float, lock: Float) {
    if (reveal <= 0f) return
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .graphicsLayer {
                translationY = -(size.height + 8.dp.toPx()) + lock * 12.dp.toPx()
                alpha = (reveal * (0.5f + lock * 0.5f)).coerceIn(0f, 1f)
            }
            .shadow(3.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .background(cs.surfaceContainerHighest.copy(alpha = 0.96f).compositeOver(cs.surface), shape)
            .padding(vertical = 7.dp, horizontal = 6.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SymbolIcon(Symbols.lock, color = if (lock > 0.6f) cs.primary else cs.onSurfaceVariant, size = 16.dp)
            SymbolIcon(Symbols.keyboard_arrow_up, color = cs.onSurfaceVariant, size = 14.dp)
        }
    }
}

private val ButtonSize: Dp = 48.dp

private enum class ButtonForm { Square, Cookie, Round }

/**
 * The button's shape, Material 3 Expressive's shape morphing (deviation from the original's
 * round button, the owner's pick): a rounded square while it records nothing yet, an eight-lobed
 * cookie once there is something to send — turning an eighth as it gets there — and a circle while
 * recording. Each change morphs from the shape shown into the new one on a soft spring.
 */
private class ButtonShapeMorph {
    private val forms = mapOf(
        ButtonForm.Square to RoundedPolygon(numVertices = 4, radius = SQUARE_RADIUS, rounding = CornerRounding(0.62f)),
        ButtonForm.Cookie to RoundedPolygon.star(numVerticesPerRadius = 8, radius = 1f, innerRadius = 0.84f, rounding = CornerRounding(0.28f)),
        ButtonForm.Round to RoundedPolygon.circle(numVertices = 12, radius = 0.94f),
    )
    private val turns = mapOf(ButtonForm.Square to 45f, ButtonForm.Cookie to 22.5f, ButtonForm.Round to 0f)
    private var from = ButtonForm.Square
    private var to = ButtonForm.Square
    private var morph = Morph(forms.getValue(from), forms.getValue(to))
    private val progress = Animatable(1f)
    private val androidPath = android.graphics.Path()
    private val path = androidPath.asComposePath()

    suspend fun moveTo(form: ButtonForm) {
        if (form == to) return
        from = if (progress.value >= 0.5f) to else from
        to = form
        morph = Morph(forms.getValue(from), forms.getValue(to))
        progress.snapTo(0f)
        progress.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 380f))
    }

    fun draw(scope: DrawScope, color: Color) = with(scope) {
        val t = progress.value
        morph.toPath(t.coerceIn(0f, 1f), androidPath)
        val turn = turns.getValue(from) + (turns.getValue(to) - turns.getValue(from)) * t
        val half = size.minDimension / 2f
        withTransform({
            translate(size.width / 2f, size.height / 2f)
            rotate(turn, pivot = Offset.Zero)
            scale(half, half, pivot = Offset.Zero)
        }) { drawPath(path, color) }
    }
}

private const val SQUARE_RADIUS = 1.36f
