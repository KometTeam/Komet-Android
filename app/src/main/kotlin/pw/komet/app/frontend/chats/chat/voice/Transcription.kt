package pw.komet.app.frontend.chats.chat.voice

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.R
import pw.komet.app.data.chats.Transcript
import pw.komet.app.data.chats.TranscriptionRepository
import pw.komet.app.data.chats.TranscriptionStatus
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.ChatMessage
import pw.komet.app.frontend.widgets.Haptics

/** A voice's or a note's transcription and how to ask for it; the message is the forward's source when forwarded. */
internal class TranscriptHandle(val transcript: Transcript?, val toggle: () -> Unit) {
    val busy: Boolean get() = transcript?.status == TranscriptionStatus.Requested
    val working: Boolean get() = busy || transcript?.status == TranscriptionStatus.Processing
    val shown: Boolean get() = transcript?.expanded == true
}

@Composable
internal fun rememberTranscript(chatId: Long, message: ChatMessage, mediaId: Long): TranscriptHandle? {
    val repository = LocalAccountSession.current.transcriptions
    val sourceChat = message.forwarded?.chatId ?: chatId
    val sourceMessage = (message.forwarded?.messageId ?: message.id).toLongOrNull() ?: return null
    if (mediaId <= 0 || sourceMessage <= 0 || message.sending || message.failed) return null
    val items by repository.items.collectAsStateWithLifecycle()
    val transcript = items[TranscriptionRepository.key(sourceChat, sourceMessage)]
    val toggle = remember(repository, sourceChat, sourceMessage, mediaId) {
        { repository.toggle(sourceChat, sourceMessage, mediaId) }
    }
    return TranscriptHandle(transcript, toggle)
}

/** The original's "Т" beside a voice's wave: 40 dp, a spinner while the server is first asked. */
@Composable
internal fun TranscribeButton(handle: TranscriptHandle, color: Color) {
    TranscribeTapTarget(handle, Modifier.size(40.dp), busy = handle.busy, color = color) {
        Text(stringResource(R.string.voice_bubble_transcribe), color = color, fontSize = 14.sp, fontWeight = FontWeight.W600)
    }
}

/**
 * The note's own: a 30 dp dark pill on the circle's corner, an arrow and "T" (the arrow turned up
 * while the text is open), a spinner while the server works on it.
 */
@Composable
internal fun NoteTranscribeButton(handle: TranscriptHandle, modifier: Modifier = Modifier) {
    TranscribeTapTarget(
        handle,
        modifier
            .height(30.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 9.dp),
        busy = handle.working,
        color = Color.White,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SymbolIcon(if (handle.shown) Symbols.keyboard_arrow_up else Symbols.arrow_right_alt, Color.White, size = 15.dp)
            Text("T", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.W700, lineHeight = 13.sp)
        }
    }
}

@Composable
private fun TranscribeTapTarget(
    handle: TranscriptHandle,
    modifier: Modifier,
    busy: Boolean,
    color: Color,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    Box(
        modifier = modifier
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                Haptics.tap(view)
                handle.toggle()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(color = color, strokeWidth = 1.5.dp, modifier = Modifier.size(14.dp))
        } else {
            content()
        }
    }
}

/** The text under the bubble, at most 132 dp high and scrolled inside; it opens and closes over 200 ms. */
@Composable
internal fun TranscriptText(
    handle: TranscriptHandle,
    color: Color,
    fontSize: TextUnit,
    failedText: Int,
    modifier: Modifier = Modifier,
    showProcessing: Boolean = true,
    container: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
) {
    Box(modifier.animateContentSize(tween(200, easing = EaseOut))) {
        val transcript = handle.transcript
        if (!handle.shown || transcript == null || transcript.status == TranscriptionStatus.Requested) return@Box
        if (!showProcessing && transcript.status == TranscriptionStatus.Processing) return@Box
        val text = when (transcript.status) {
            TranscriptionStatus.Ready -> transcript.text?.ifEmpty { null } ?: stringResource(R.string.transcription_not_recognized)
            TranscriptionStatus.Processing -> stringResource(R.string.voice_bubble_transcribing)
            else -> stringResource(failedText)
        }
        container {
            Text(
                text = text,
                color = color,
                fontSize = fontSize,
                lineHeight = fontSize * 1.3f,
                modifier = Modifier.heightIn(max = 132.dp).verticalScroll(rememberScrollState()),
            )
        }
    }
}
