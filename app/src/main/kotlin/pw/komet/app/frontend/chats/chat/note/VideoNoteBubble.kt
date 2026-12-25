package pw.komet.app.frontend.chats.chat.note

import pw.komet.app.frontend.widgets.LayoutRef
import pw.komet.app.frontend.chats.chat.autoplay.AutoplayClip
import pw.komet.app.frontend.chats.chat.autoplay.AutoplaySurface
import pw.komet.app.frontend.chats.chat.autoplay.coverTransform
import pw.komet.app.core.config.ChatPreferences
import android.graphics.Matrix
import android.view.TextureView
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import pw.komet.app.R
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import pw.komet.app.frontend.chats.chat.ChatMessage
import pw.komet.app.frontend.chats.chat.voice.NoteTranscribeButton
import pw.komet.app.frontend.chats.chat.voice.TranscriptText
import pw.komet.app.frontend.chats.chat.voice.rememberTranscript
import pw.komet.app.frontend.chats.chat.MediaAttach
import pw.komet.app.frontend.chats.chat.TimeAndStatus
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.UploadProgressRing
import pw.komet.app.frontend.widgets.unclippedBounds

/**
 * A round note, the original's `VideoNoteBubble`: a 210 dp circle that plays in place on a tap
 * and grows to 1.7× while it plays, a seek ring with a knob round it once the video is open,
 * and under it the time on the left — where playback is, or how long the note is — and the
 * clock on the right. No bubble behind it.
 *
 * A touch on the ring seeks or scrubs; anywhere else in the circle it plays or pauses. A long
 * press goes to the message menu, as it does on every other bubble. A note in view that is not
 * the one open plays by itself, muted, under the original's crossed-out speaker
 * ([AutoplaySurface]); a tap then plays it from the start with sound.
 */
@Composable
internal fun VideoNoteContent(
    message: ChatMessage,
    chatId: Long,
    note: MediaAttach,
    isMe: Boolean,
    textColor: Color,
    dimColor: Color,
    otherReadTime: Long,
    widthLimit: Dp,
    playback: VideoNotePlayback?,
    uploading: Float?,
    onTap: () -> Unit,
    onFailedTap: (() -> Unit)?,
    onLongPress: (Offset) -> Unit,
) {
    val active = playback != null && note.videoId != 0L && playback.activeId == note.videoId
    val ready = active && playback!!.ready
    val scrubbing = ready && playback!!.scrubbing
    val playingNow = ready && playback!!.playing && !scrubbing
    val expanded = active && (playback!!.playing || scrubbing)
    val grow by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(EXPAND_MILLIS, easing = LinearEasing),
        label = "noteGrow",
    )

    if (playback != null && !message.sending && !message.failed && ChatPreferences[ChatPreferences.Flag.AUTO_DOWNLOAD_VIDEO_NOTE]) {
        LaunchedEffect(note.videoId) { playback.preload(chatId, message.id, note) }
    }

    val transcript = rememberTranscript(chatId, message, note.videoId)
    BoxWithConstraints {
    val room = min(widthLimit, maxWidth)
    val size = min(BASE_SIZE * (1f + (EXPANDED_SCALE - 1f) * EaseOutCubic.transform(grow)), room)
    Column(horizontalAlignment = Alignment.End) {
        Box {
        NoteCircle(
            messageId = message.id,
            autoplay = !message.sending && !message.failed,
            note = note,
            size = size,
            playback = playback,
            active = active,
            ready = ready,
            scrubbing = scrubbing,
            playingNow = playingNow,
            uploading = uploading,
            onTap = onFailedTap ?: onTap,
            onLongPress = onLongPress,
        )
        if (transcript != null && uploading == null) NoteTranscribeButton(transcript, Modifier.align(Alignment.TopEnd))
        }
        if (transcript != null) {
            val cs = MaterialTheme.colorScheme
            TranscriptText(
                handle = transcript,
                color = textColor.copy(alpha = 0.8f),
                fontSize = 13.sp,
                failedText = R.string.video_note_bubble_transcription_failed,
                showProcessing = false,
                container = { content ->
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .width(size)
                            .clip(RoundedCornerShape(14.dp))
                            .background(cs.surfaceContainerHigh.copy(alpha = 0.92f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) { content() }
                },
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.width(size), verticalAlignment = Alignment.CenterVertically) {
            val totalMs = if (ready && playback!!.durationMs > 0) playback.durationMs else note.durationMs
            val shownMs = if (ready && (playback!!.playing || scrubbing)) {
                (playback.progress * totalMs).toLong()
            } else {
                totalMs + 500
            }
            Text(
                text = formatClock(shownMs),
                color = textColor.copy(alpha = 0.7f),
                fontSize = 11.sp,
                lineHeight = 13.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
            Spacer(Modifier.weight(1f))
            TimeAndStatus(message, isMe, dimColor, otherReadTime)
        }
    }
    }
}

@Composable
private fun NoteCircle(
    messageId: String,
    autoplay: Boolean,
    note: MediaAttach,
    size: Dp,
    playback: VideoNotePlayback?,
    active: Boolean,
    ready: Boolean,
    scrubbing: Boolean,
    playingNow: Boolean,
    uploading: Float?,
    onTap: () -> Unit,
    onLongPress: (Offset) -> Unit,
) {
    val bounds = remember { LayoutRef(Rect.Zero) }
    val currentReady by rememberUpdatedState(ready)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val acceptsTaps = uploading == null
    Box(
        modifier = Modifier
            .size(size)
            .onGloballyPositioned { bounds.value = it.unclippedBounds() }
            .clip(CircleShape)
            .pointerInput(playback, acceptsTaps) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val ring = NoteRingGeometry(this.size.width.toFloat(), NoteRingGeometry.KNOB.dp.toPx(), density)
                    if (playback != null && currentReady && ring.grabs(down.position, playback.progress)) {
                        down.consume()
                        followRing(down.id, down.position, ring, playback, viewConfiguration.touchSlop)
                        return@awaitEachGesture
                    }
                    when (awaitTapOrHold(down.id, viewConfiguration.longPressTimeoutMillis)) {
                        Press.Tap -> if (acceptsTaps) currentOnTap()
                        Press.Hold -> {
                            currentOnLongPress(bounds.value.topLeft + down.position)
                            awaitRelease(down.id)
                        }
                        Press.Taken -> Unit
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        NotePoster(note)
        val muted = if (!active && playback != null && note.videoId != 0L) {
            val clip = remember(messageId, note) { AutoplayClip.Note(messageId, note) }
            val downloads = ChatPreferences[ChatPreferences.Flag.AUTO_DOWNLOAD_VIDEO_NOTE] ||
                remember(note.videoId) { playback.isCached(note) }
            AutoplaySurface(clip, enabled = autoplay && uploading == null && downloads)
        } else {
            false
        }
        if (active && playback != null) NoteVideo(playback)
        if (uploading != null) {
            UploadProgressRing(uploading, Modifier.fillMaxSize())
            return@Box
        }
        if (ready && playback != null) NoteRing(playback, scrubbing)
        if (muted) MutedBadge(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
        if (!playingNow && !muted) PlayBadge(loading = playback?.isLoading(note) == true, failed = playback?.isFailed(note) == true)
    }
}

/** The thumbnail the server made, over the few bytes of preview that arrive with the message. */
@Composable
private fun NotePoster(note: MediaAttach) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(cs.surfaceContainerHighest)) {
        if (note.previewBytes != null) {
            AsyncImage(
                model = note.previewBytes,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        if (!note.thumbnailUrl.isNullOrEmpty()) {
            AsyncImage(
                model = note.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/**
 * The picture, in a TextureView so the circle can clip it, cropped to fill it whatever shape
 * the video has — the original's `BoxFit.cover`. Until the first frame it draws nothing, so
 * the poster underneath stays in view.
 */
@Composable
private fun NoteVideo(playback: VideoNotePlayback) {
    val video by rememberUpdatedState(playback.videoSize)
    AndroidView(
        factory = { context ->
            TextureView(context).also { view ->
                view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    view.setTransform(coverTransform(view.width, view.height, video))
                }
                playback.attach(view)
            }
        },
        update = { view -> view.setTransform(coverTransform(view.width, view.height, video)) },
        onRelease = playback::detach,
        modifier = Modifier.fillMaxSize(),
    )
}

/** A 3 dp track in white at 30%, the played part in the accent, and a white-rimmed knob. */
@Composable
private fun NoteRing(playback: VideoNotePlayback, scrubbing: Boolean) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        val knob = (if (scrubbing) NoteRingGeometry.KNOB_SCRUBBING else NoteRingGeometry.KNOB).dp.toPx()
        val ring = NoteRingGeometry(size.width, knob, density)
        drawRing(ring, playback.progress, knob, accent)
    }
}

private fun DrawScope.drawRing(ring: NoteRingGeometry, progress: Float, knob: Float, accent: Color) {
    val stroke = NoteRingGeometry.STROKE.dp.toPx()
    val center = ring.center
    val radius = ring.radius
    drawCircle(Color.White.copy(alpha = 0.3f), radius, center, style = Stroke(stroke))
    val sweep = 360f * progress.coerceIn(0f, 1f)
    if (sweep > 0f) {
        drawArc(
            color = accent,
            startAngle = -90f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2, radius * 2),
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
    val at = ring.knobCenter(progress)
    drawCircle(Color.Black.copy(alpha = 0.26f), knob + 1.dp.toPx(), at)
    drawCircle(Color.White, knob, at)
    drawCircle(accent, knob - 2.5.dp.toPx(), at)
}

/** 52 dp, black at 45%: the play arrow, a spinner while the file comes, or the error mark. */
@Composable
private fun PlayBadge(loading: Boolean, failed: Boolean) {
    Box(
        Modifier.size(52.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
            failed -> SymbolIcon(Symbols.error, color = Color.White, size = 30.dp)
            else -> SymbolIcon(Symbols.play_arrow, color = Color.White, size = 30.dp, fill = true)
        }
    }
}

/** The original's sign that a note is playing by itself, silently: tap for the sound. */
@Composable
private fun MutedBadge(modifier: Modifier) {
    Box(
        modifier.size(30.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(Symbols.volume_off, color = Color.White, size = 17.dp)
    }
}

/**
 * A touch that began on the ring: lifted without moving it seeks there; moved past the slop
 * it scrubs, turning the knob by the angle the finger turns.
 */
private suspend fun AwaitPointerEventScope.followRing(
    id: PointerId,
    start: Offset,
    ring: NoteRingGeometry,
    playback: VideoNotePlayback,
    slop: Float,
) {
    var dragging = false
    var lastAngle = ring.angleAt(start)
    var fraction = playback.progress
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id }
        if (change == null || !change.pressed) {
            if (dragging) playback.scrubEnd() else if (change != null) playback.seek(ring.progressAt(start))
            return
        }
        change.consume()
        if (!dragging) {
            if ((change.position - start).getDistance() <= slop) continue
            dragging = true
            fraction = ring.progressAt(start)
            lastAngle = ring.angleAt(change.position)
            playback.scrubStart(fraction)
            continue
        }
        val angle = ring.angleAt(change.position)
        fraction = ring.advance(fraction, NoteRingGeometry.angleDelta(lastAngle, angle))
        lastAngle = angle
        playback.scrubTo(fraction)
    }
}

private enum class Press { Tap, Hold, Taken }

private suspend fun AwaitPointerEventScope.awaitTapOrHold(id: PointerId, timeoutMillis: Long): Press {
    var outcome = Press.Hold
    withTimeoutOrNull(timeoutMillis) {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == id }
            if (change == null || change.isConsumed) {
                outcome = Press.Taken
                return@withTimeoutOrNull
            }
            if (!change.pressed) {
                change.consume()
                outcome = Press.Tap
                return@withTimeoutOrNull
            }
        }
    }
    return outcome
}

private suspend fun AwaitPointerEventScope.awaitRelease(id: PointerId) {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return
        change.consume()
        if (!change.pressed) return
    }
}

/** "m:ss", as the original's `formatSecondsMmSs`. */
private fun formatClock(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private val BASE_SIZE = 210.dp
private const val EXPANDED_SCALE = 1.7f
private const val EXPAND_MILLIS = 280
