package pw.komet.app.frontend.chats.chat.voice

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.frontend.chats.chat.ComposerRecording
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * What stands in for the text field while a recording is held, as the original's
 * `_recordingIndicator` draws it: a blinking dot, the running time, and then, for a voice,
 * the dot swells with it and the live wave runs — or "Cancel" once the finger starts sliding
 * left — with the slide hint at the end; for a round note, the hint alone, centred, firming
 * up as the finger slides. Once locked, a bin at the end throws the recording away.
 */
@Composable
internal fun RecordingIndicator(recording: ComposerRecording, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val voice = recording as? VoiceRecordController
    Row(
        modifier = modifier.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RecordingDot(voice?.amplitude ?: 0f, cs.error)
        Spacer(Modifier.width(12.dp))
        Text(
            text = formatElapsed(recording.elapsedMs),
            style = TextStyle(
                color = cs.onSurface,
                fontSize = 16.sp,
                lineHeight = 19.sp,
                fontFeatureSettings = "tnum",
            ),
        )
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            val drag = recording.cancelDrag
            when {
                voice == null -> Text(
                    text = stringResource(R.string.note_record_slide_hint),
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .alpha((0.55f + drag * 0.45f).coerceIn(0f, 1f)),
                )
                drag > 0.01f -> Row(
                    modifier = Modifier.alpha((0.45f + drag * 0.55f).coerceIn(0f, 1f)),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SymbolIcon(Symbols.arrow_back, color = cs.onSurfaceVariant, size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.voice_record_cancel),
                        color = cs.onSurfaceVariant,
                        fontSize = 14.sp,
                        lineHeight = 17.sp,
                    )
                }
                else -> LiveWave(voice.levels, cs.primary.copy(alpha = 0.85f))
            }
        }
        Spacer(Modifier.width(8.dp))
        if (recording.locked) {
            Box(
                Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { recording.stop(cancel = true) }
                    .padding(horizontal = 4.dp),
            ) {
                SymbolIcon(Symbols.delete, color = cs.error, size = 22.dp)
            }
        } else if (voice != null) {
            Text(
                text = stringResource(R.string.voice_record_slide_hint),
                color = cs.onSurfaceVariant.copy(alpha = 0.6f),
                fontSize = 11.sp,
                lineHeight = 13.sp,
            )
        }
    }
}

/** Fades 1 → 0.25 and back every 900 ms, and swells up to 1.7× with the voice. */
@Composable
private fun RecordingDot(amplitude: Float, color: Color) {
    val blink by rememberInfiniteTransition(label = "dot").animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "blink",
    )
    val swell by animateFloatAsState(amplitude, tween(120), label = "swell")
    Box(
        Modifier
            .size(12.dp)
            .graphicsLayer {
                alpha = blink
                scaleX = 1f + swell * 0.7f
                scaleY = 1f + swell * 0.7f
            }
            .background(color, CircleShape),
    )
}

/**
 * The newest levels, one 3 dp bar in every 5 dp, right-aligned so the wave grows out of the
 * right edge — the original's `_LiveWavePainter`. The list is read while drawing, so a new
 * level redraws the wave and nothing else.
 */
@Composable
private fun LiveWave(levels: List<Float>, color: Color) {
    Canvas(Modifier.fillMaxWidth().height(26.dp)) {
        val slot = 5.dp.toPx()
        val bar = 3.dp.toPx()
        val count = (size.width / slot).toInt()
        if (count <= 0 || levels.isEmpty()) return@Canvas
        val visible = levels.takeLast(count)
        val start = size.width - visible.size * slot
        val center = size.height / 2
        val minimum = 2.dp.toPx()
        visible.forEachIndexed { index, level ->
            val height = (level * size.height).coerceIn(minimum, size.height)
            drawRoundRect(
                color = color,
                topLeft = Offset(start + index * slot + (slot - bar) / 2, center - height / 2),
                size = Size(bar, height),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}

/** "m:ss,d" — the original's `formatVoiceElapsed`, tenths after a comma in every language. */
private fun formatElapsed(ms: Long): String {
    val seconds = ms / 1000
    return "%d:%02d,%d".format(seconds / 60, seconds % 60, (ms % 1000) / 100)
}
