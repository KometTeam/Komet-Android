package pw.komet.app.frontend.chats.chat.voice

import pw.komet.app.ui.format.formatSeconds
import pw.komet.app.R

import pw.komet.app.core.config.ChatPreferences
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.frontend.chats.chat.ChatMessage
import pw.komet.app.frontend.chats.chat.SenderName
import pw.komet.app.frontend.chats.chat.TimeAndStatus
import pw.komet.app.frontend.chats.chat.VoiceAttach
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * A voice message, as the original's `voice_bubble.dart` draws it: a round button, a wave
 * that fills as it plays and can be tapped or dragged to seek, and under it the elapsed (or
 * total) time on the left and the clock on the right.
 *
 * A voice still on its way up has no file to play: the button carries the upload ring
 * instead ([uploading] is the share sent, 0..1), and neither it nor the wave responds. Once
 * the send has failed, both hand the tap to [onFailedTap], which offers the retry.
 *
 * The "Т" beside the wave asks for the text, which opens under the wave in place of the clock
 * ([TranscriptionRepository]).
 *
 * Not ported yet: the playback pill the original keeps on screen while a voice plays in another chat.
 */
@Composable
internal fun VoiceContent(
    voice: VoiceAttach,
    message: ChatMessage,
    chatId: Long,
    isMe: Boolean,
    showSenderName: Boolean,
    textColor: Color,
    dimColor: Color,
    otherReadTime: Long,
    playback: VoicePlayback,
    uploading: Float?,
    onFailedTap: (() -> Unit)?,
    onSenderTap: (Long) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val accent = if (isMe) cs.onPrimaryContainer else cs.primary
    val transcript = rememberTranscript(chatId, message, voice.audioId)
    val autoDownload = ChatPreferences[ChatPreferences.Flag.AUTO_DOWNLOAD_VOICE]
    if (autoDownload && uploading == null && !message.sending && !message.failed) {
        LaunchedEffect(voice.audioId) { playback.prefetch(voice) }
    }

    Column(Modifier.width(VoiceWidth).padding(horizontal = 14.dp, vertical = 10.dp)) {
        if (showSenderName) {
            SenderName(
                message.senderId,
                Modifier.padding(bottom = 2.dp).clickable { onSenderTap(message.senderId) },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayButton(voice, isMe, accent, playback, uploading, onFailedTap)
            Spacer(Modifier.width(10.dp))
            SeekableWave(
                voice = voice,
                playback = playback,
                seekable = !message.sending && !message.failed,
                activeColor = accent,
                inactiveColor = textColor.copy(alpha = 0.35f),
                modifier = Modifier.weight(1f),
            )
            if (transcript != null) {
                Spacer(Modifier.width(8.dp))
                TranscribeButton(transcript, textColor.copy(alpha = 0.6f))
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(Modifier.widthIn(min = 32.dp), contentAlignment = Alignment.Center) {
                val shownSeconds by remember(playback, voice.audioId, voice.durationMs) {
                    derivedStateOf {
                        val position = playback.positionOf(voice)
                        ((if (position > 0L) position else voice.durationMs) + 500) / 1000
                    }
                }
                Text(
                    text = formatSeconds(shownSeconds),
                    color = textColor.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    lineHeight = 13.2.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            if (transcript != null) {
                TranscriptText(
                    handle = transcript,
                    color = textColor.copy(alpha = 0.8f),
                    fontSize = 12.sp,
                    failedText = R.string.voice_bubble_transcription_failed,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (transcript?.shown != true) TimeAndStatus(message, isMe, dimColor, otherReadTime)
        }
        if (transcript?.shown == true) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TimeAndStatus(message, isMe, dimColor, otherReadTime)
            }
        }
    }
}

@Composable
private fun PlayButton(
    voice: VoiceAttach,
    isMe: Boolean,
    accent: Color,
    playback: VoicePlayback,
    uploading: Float?,
    onFailedTap: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    val downloading = playback.downloadProgress(voice)
    val icon = when {
        playback.activeId == voice.audioId && playback.playing -> Symbols.pause
        playback.isDownloaded(voice) -> Symbols.play_arrow
        else -> Symbols.arrow_downward
    }
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(if (isMe) cs.onPrimaryContainer.copy(alpha = 0.12f) else cs.primaryContainer)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = uploading == null,
            ) { if (onFailedTap != null) onFailedTap() else playback.toggle(voice) },
        contentAlignment = Alignment.Center,
    ) {
        if (uploading != null) {
            UploadRing(uploading, accent)
        } else if (downloading != null) {
            val ring = Modifier.padding(4.dp).size(24.dp)
            if (downloading > 0f) {
                CircularProgressIndicator(
                    progress = { downloading },
                    modifier = ring,
                    color = accent,
                    trackColor = accent.copy(alpha = 0.2f),
                    strokeWidth = 2.dp,
                )
            } else {
                CircularProgressIndicator(modifier = ring, color = accent, strokeWidth = 2.dp)
            }
        } else {
            AnimatedContent(
                targetState = icon,
                transitionSpec = { scaleIn(tween(160)) togetherWith scaleOut(tween(160)) },
                label = "voice",
            ) { glyph ->
                SymbolIcon(glyph, color = accent, size = 18.dp)
            }
        }
    }
}

/**
 * The original's `_buildUploadIndicator`: the ring eases to each new share over 220 ms, and
 * once everything is up it spins while the server makes the file servable.
 */
@Composable
private fun UploadRing(uploaded: Float, accent: Color) {
    val shown by animateFloatAsState(
        targetValue = uploaded.coerceIn(0f, 1f),
        animationSpec = tween(220, easing = EaseOut),
        label = "upload",
    )
    val ring = Modifier.padding(4.dp).size(24.dp)
    val complete by remember { derivedStateOf { shown >= 1f } }
    if (complete) {
        CircularProgressIndicator(modifier = ring, color = accent, trackColor = accent.copy(alpha = 0.2f), strokeWidth = 2.dp)
    } else {
        CircularProgressIndicator(
            progress = { shown },
            modifier = ring,
            color = accent,
            trackColor = accent.copy(alpha = 0.2f),
            strokeWidth = 2.dp,
        )
    }
}

/**
 * The wave. A tap seeks (or, before the file is here, starts fetching it); a horizontal drag
 * scrubs. The hit area is taller than the drawing, as it is in the original. A voice not yet
 * [seekable] takes no gesture at all, so a tap reaches the bubble underneath.
 */
@Composable
private fun SeekableWave(
    voice: VoiceAttach,
    playback: VoicePlayback,
    seekable: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier,
) {
    val currentVoice by rememberUpdatedState(voice)
    val downloaded = playback.isDownloaded(voice)
    val loudest = remember(voice.wave) { (voice.wave.maxOrNull() ?: 1).coerceAtLeast(1) }
    Box(
        modifier = modifier
            .height(32.dp)
            .then(if (seekable) Modifier.seekGestures(playback) { currentVoice } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            val progress = if (voice.durationMs > 0L) {
                (playback.positionOf(voice).toFloat() / voice.durationMs).coerceIn(0f, 1f)
            } else {
                0f
            }
            if (voice.wave.isEmpty()) {
                drawTrack(progress, activeColor, inactiveColor)
            } else {
                drawBars(voice.wave, loudest, progress, activeColor, inactiveColor)
            }
            if (downloaded && progress > 0f) drawKnob(progress, activeColor)
        }
    }
}

/** [voice] is read at the gesture, not captured, since the bubble keeps its modifier. */
private fun Modifier.seekGestures(playback: VoicePlayback, voice: () -> VoiceAttach): Modifier =
    pointerInput(playback) {
        detectTapGestures { offset ->
            playback.seek(voice(), offset.x / size.width)
        }
    }.pointerInput(playback) {
        detectHorizontalDragGestures(
            onDragStart = { offset ->
                playback.scrubStart(voice())
                playback.scrubTo(voice(), offset.x / size.width)
            },
            onDragEnd = playback::scrubEnd,
            onDragCancel = playback::scrubEnd,
        ) { change, _ ->
            playback.scrubTo(voice(), change.position.x / size.width)
        }
    }

/** No amplitudes came with the message: a plain track stands in for the wave. */
private fun DrawScope.drawTrack(progress: Float, active: Color, inactive: Color) {
    val center = size.height / 2
    val stroke = 3.dp.toPx()
    drawLine(inactive, Offset(0f, center), Offset(size.width, center), stroke, StrokeCap.Round)
    if (progress > 0f) {
        drawLine(active, Offset(0f, center), Offset(size.width * progress, center), stroke, StrokeCap.Round)
    }
}

/** One bar per amplitude, scaled to the loudest; a bar is lit once playback passes its middle. */
private fun DrawScope.drawBars(wave: List<Int>, loudest: Int, progress: Float, active: Color, inactive: Color) {
    val count = wave.size
    val slot = size.width / count
    val barWidth = (slot * 0.55f).coerceIn(1.dp.toPx(), 3.dp.toPx())
    val center = size.height / 2
    val minHeight = 2.dp.toPx()
    wave.forEachIndexed { index, amplitude ->
        val height = (amplitude.toFloat() / loudest * size.height).coerceIn(minHeight, size.height)
        drawRoundRect(
            color = if ((index + 0.5f) / count <= progress) active else inactive,
            topLeft = Offset(index * slot + (slot - barWidth) / 2, center - height / 2),
            size = Size(barWidth, height),
            cornerRadius = CornerRadius(barWidth / 2),
        )
    }
}

private fun DrawScope.drawKnob(progress: Float, color: Color) {
    val width = 3.dp.toPx()
    val x = (size.width * progress).coerceIn(width / 2, size.width - width / 2)
    drawRoundRect(
        color = color,
        topLeft = Offset(x - width / 2, 0f),
        size = Size(width, size.height),
        cornerRadius = CornerRadius(width / 2),
    )
}

private val VoiceWidth = 240.dp + 28.dp
