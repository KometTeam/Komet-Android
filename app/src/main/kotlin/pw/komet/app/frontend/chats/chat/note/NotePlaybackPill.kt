package pw.komet.app.frontend.chats.chat.note

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.chats.chat.MessageTarget
import pw.komet.app.frontend.widgets.ScreenNavigator
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.formatClock

private val PillHeight = 30.dp

/** Opens the chat of [track] at its note — what the pill does outside that chat. */
fun ScreenNavigator.openNote(track: NoteTrack) {
    val id = track.messageId.toLongOrNull()
    push("Chat") {
        ChatScreen(
            chatId = track.chatId,
            onBack = { pop() },
            openAt = id?.let { MessageTarget(track.messageId, track.time.takeIf { t -> t > 0 } ?: (it shr 16)) },
        )
    }
}

/**
 * The original's `MediaPlaybackPill` for a round note: play/pause, "<author> at <clock>", the
 * speed (1X → 1.5X → 2X) and a cross that stops the note, over a 2 dp progress line; a tap on
 * the rest opens the note's message. It is the original's way to close a note that plays on
 * after its chat was left. It slides open and shut over 200 ms (deviation, Telegram's
 * `FragmentContextView`); voices are not on it, since a voice stops with its chat here.
 */
@Composable
fun NotePlaybackPill(
    onOpen: (NoteTrack) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(PillHeight / 2),
    margin: PaddingValues = PaddingValues(0.dp),
) {
    val context = LocalContext.current
    val playback = remember { VideoNotePlayback.shared(context) }
    val current = playback.track
    var shown by remember { mutableStateOf(current) }
    if (current != null) shown = current
    AnimatedVisibility(
        visible = current != null,
        modifier = modifier,
        enter = expandVertically(tween(200)) + fadeIn(tween(200)),
        exit = shrinkVertically(tween(200)) + fadeOut(tween(200)),
    ) {
        shown?.let { track -> PillSurface(playback, track, shape, margin, onOpen) }
    }
}

@Composable
private fun PillSurface(
    playback: VideoNotePlayback,
    track: NoteTrack,
    shape: Shape,
    margin: PaddingValues,
    onOpen: (NoteTrack) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val view = LocalView.current
    val author = if (track.senderId == account.accountId) {
        stringResource(R.string.playback_pill_you)
    } else {
        account.contacts.get(track.senderId)?.name ?: track.senderId.toString()
    }
    val label = buildString {
        append(author)
        if (track.time > 0) append(' ').append(stringResource(R.string.playback_pill_at)).append(' ').append(formatClock(track.time))
    }
    Box(Modifier.padding(margin)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(PillHeight)
                .clip(shape)
                .background(cs.surfaceContainerHigh)
                .clickable { onOpen(track) }
                .drawWithContent {
                    drawContent()
                    val line = 2.dp.toPx()
                    drawRect(cs.primary, Offset(0f, size.height - line), Size(size.width * playback.progress, line))
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTap(if (playback.playing) Symbols.pause else Symbols.play_arrow, cs.primary, 19.dp) {
                Haptics.tap(view)
                playback.playPause()
            }
            Text(
                label,
                Modifier.weight(1f),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val speed = playback.speed
            val speedText = (if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()) + "X"
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .clickable(remember { MutableInteractionSource() }, ripple(bounded = false, radius = 22.dp)) {
                        Haptics.selection(view)
                        playback.cycleSpeed()
                    }
                    .border(1.2.dp, cs.onSurfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(speedText, color = cs.onSurfaceVariant, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.W600)
            }
            IconTap(Symbols.close, cs.onSurfaceVariant, 17.dp) {
                Haptics.tap(view)
                playback.stop()
            }
        }
    }
}

@Composable
private fun IconTap(icon: Int, color: androidx.compose.ui.graphics.Color, size: Dp, onTap: () -> Unit) {
    Box(
        Modifier
            .fillMaxHeight()
            .clickable(remember { MutableInteractionSource() }, ripple(bounded = false, radius = 22.dp), onClick = onTap)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(icon, color = color, size = size, fill = true)
    }
}
