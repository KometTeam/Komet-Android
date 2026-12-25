package pw.komet.app.frontend.chats.chat.attach.video

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The trimmer under a video, the original's `TrimBar`: a strip of frames, the parts outside
 * the kept piece dimmed, a handle at each end and the playhead.
 *
 * A press near a handle moves that end — never closer to the other than
 * [VideoEdit.MIN_TRIM_MS] — and scrubs the player with it; anywhere else it scrubs inside the
 * kept piece. [position] is read only where the playhead is placed, so playback moves the
 * playhead without recomposing the bar.
 */
@Composable
internal fun TrimBar(
    frames: List<ImageBitmap?>,
    durationMs: Long,
    startMs: Long,
    endMs: Long,
    accent: Color,
    position: () -> Long,
    onScrub: (positionMs: Long, active: Boolean) -> Unit,
    onTrim: (startMs: Long, endMs: Long, active: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val start by rememberUpdatedState(startMs)
    val end by rememberUpdatedState(endMs)
    val total by rememberUpdatedState(durationMs)
    val density = LocalDensity.current
    val reach = with(density) { HANDLE_REACH.toPx() }

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(BAR_HEIGHT)
            .clip(RoundedCornerShape(8.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat()
                    if (width <= 0f || total <= 0L) return@awaitEachGesture
                    fun at(x: Float) = ((x / width).coerceIn(0f, 1f) * total).roundToInt().toLong()
                    fun inside(value: Long) = value.coerceIn(start, if (end > 0L) end else total)
                    val startX = start.toFloat() / total * width
                    val endX = end.toFloat() / total * width
                    val toStart = abs(down.position.x - startX)
                    val toEnd = abs(down.position.x - endX)
                    val target = when {
                        toStart <= toEnd && toStart < reach -> TARGET_START
                        toEnd < reach -> TARGET_END
                        else -> TARGET_SCRUB
                    }
                    if (target == TARGET_SCRUB) onScrub(inside(at(down.position.x)), true)
                    drag(down.id) { change ->
                        change.consume()
                        val value = at(change.position.x)
                        when (target) {
                            TARGET_START -> {
                                val limit = (end - VideoEdit.MIN_TRIM_MS).coerceAtLeast(0L)
                                onTrim(value.coerceAtMost(limit), end, true)
                                onScrub(value, true)
                            }
                            TARGET_END -> {
                                val limit = start + VideoEdit.MIN_TRIM_MS
                                val next = value.coerceAtLeast(limit)
                                onTrim(start, next, true)
                                onScrub(next, true)
                            }
                            else -> onScrub(inside(value), true)
                        }
                    }
                    if (target != TARGET_SCRUB) onTrim(start, end, false)
                    onScrub(inside(position()), false)
                }
            },
    ) {
        val width = with(density) { maxWidth.toPx() }
        val startX = fraction(startMs, durationMs) * width
        val endX = fraction(endMs, durationMs) * width
        Filmstrip(frames)
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(Dimmed, size = size.copy(width = startX.coerceAtLeast(0f)))
                    drawRect(
                        Dimmed,
                        topLeft = androidx.compose.ui.geometry.Offset(endX, 0f),
                        size = size.copy(width = (size.width - endX).coerceAtLeast(0f)),
                    )
                    val border = 2.dp.toPx()
                    drawRect(
                        accent,
                        topLeft = androidx.compose.ui.geometry.Offset(startX, 0f),
                        size = size.copy(width = (endX - startX).coerceAtLeast(0f), height = border),
                    )
                    drawRect(
                        accent,
                        topLeft = androidx.compose.ui.geometry.Offset(startX, size.height - border),
                        size = size.copy(width = (endX - startX).coerceAtLeast(0f), height = border),
                    )
                },
        )
        Playhead(width = width, durationMs = durationMs, position = position)
        val handle = with(density) { HANDLE_WIDTH.toPx() }
        Handle(
            leading = true,
            color = accent,
            x = (startX - handle).coerceIn(0f, width),
        )
        Handle(
            leading = false,
            color = accent,
            x = endX.coerceIn(0f, (width - handle).coerceAtLeast(0f)),
        )
    }
}

@Composable
private fun Filmstrip(frames: List<ImageBitmap?>) {
    Row(Modifier.fillMaxSize().background(StripBackground)) {
        frames.forEach { frame ->
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (frame != null) {
                    Image(
                        bitmap = frame,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Playhead(width: Float, durationMs: Long, position: () -> Long) {
    val density = LocalDensity.current
    val half = with(density) { 1.5.dp.toPx() }
    Box(
        Modifier
            .offset {
                val x = fraction(position(), durationMs) * width - half
                IntOffset(x.coerceIn(0f, (width - half * 2).coerceAtLeast(0f)).roundToInt(), 0)
            }
            .padding(vertical = 2.dp)
            .width(3.dp)
            .fillMaxHeight()
            .shadow(3.dp, RoundedCornerShape(2.dp))
            .background(Color.White, RoundedCornerShape(2.dp)),
    )
}

@Composable
private fun Handle(leading: Boolean, color: Color, x: Float) {
    val shape = if (leading) {
        RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
    } else {
        RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
    }
    Box(
        Modifier
            .offset { IntOffset(x.roundToInt(), 0) }
            .width(HANDLE_WIDTH)
            .fillMaxHeight()
            .background(color, shape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 2.dp, height = 16.dp).background(Color.White, RoundedCornerShape(1.dp)))
    }
}

private fun fraction(value: Long, total: Long): Float =
    if (total <= 0L) 0f else (value.toFloat() / total).coerceIn(0f, 1f)

private val BAR_HEIGHT = 48.dp
private val HANDLE_WIDTH = 13.dp
private val HANDLE_REACH = 28.dp
private val Dimmed = Color(0x99000000)
private val StripBackground = Color(0xFF1E1E1E)
private const val TARGET_START = 0
private const val TARGET_END = 1
private const val TARGET_SCRUB = 2
