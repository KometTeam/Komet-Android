package pw.komet.app.frontend.chats.chat

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import pw.komet.app.data.media.video.VideoProbe

import pw.komet.app.ui.format.formatDurationMillis
import pw.komet.app.data.contacts.ContactRef
import pw.komet.app.frontend.widgets.LayoutRef
import pw.komet.app.ui.theme.AvatarFill
import pw.komet.app.frontend.widgets.avatarFill
import pw.komet.app.frontend.chats.chat.autoplay.AutoplayClip
import pw.komet.app.frontend.chats.chat.autoplay.AutoplaySurface
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material3.ripple
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.indication
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.ui.res.stringResource
import pw.komet.app.R
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.frontend.widgets.AnimojiMotion
import pw.komet.app.frontend.widgets.AnimojiGlyph
import pw.komet.app.frontend.observedContacts
import pw.komet.app.frontend.chats.label
import pw.komet.app.frontend.chats.chat.note.VideoNoteContent
import pw.komet.app.frontend.chats.chat.note.VideoNotePlayback
import pw.komet.app.frontend.chats.chat.voice.VoiceContent
import pw.komet.app.frontend.chats.chat.voice.VoicePlayback
import pw.komet.app.frontend.widgets.DeliveryStatusIcon
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.UploadProgressOverlay
import pw.komet.app.frontend.widgets.slot
import pw.komet.app.frontend.widgets.unclippedBounds
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.MessageFormatting
import pw.komet.app.ui.format.TextTarget
import java.util.Calendar

private val ErrorRed = Color(0xFFFF5252)
private val MediaScrim = Color(0x73000000)

private val SenderPalette = listOf(
    Color(0xFFE57373),
    Color(0xFF64B5F6),
    Color(0xFF81C784),
    Color(0xFFFFB74D),
    Color(0xFFBA68C8),
    Color(0xFF4DD0E1),
    Color(0xFFF06292),
    Color(0xFFA1887F),
)

private const val GROUP_GAP_MS = 300_000L

/**
 * The shape and colour [MessageBubble] fills a message with, or null for one drawn with no bubble
 * (a control line, a round note, a sticker, large animoji) — what the send flight grows its
 * background into.
 */
internal fun bubbleFill(message: ChatMessage, prev: ChatMessage?, next: ChatMessage?, myId: Long, cs: androidx.compose.material3.ColorScheme): Pair<androidx.compose.ui.graphics.Shape, Color>? {
    if (message.control != null) return null
    val isRoundNote = message.media.size == 1 && message.media.first().isNote
    if (isRoundNote || message.sticker != null || jumboAnimojiOf(message) != null) return null
    val isMe = message.senderId == myId
    val shape = BubbleCorners.of(shapeOf(message, prev, next), isMe, AppearanceConfig.bubbleRadius, AppearanceConfig.bubbleBehavior).toShape()
    return shape to if (isMe) cs.primaryContainer else cs.surfaceContainerHighest
}

private fun shapeOf(message: ChatMessage, prev: ChatMessage?, next: ChatMessage?): BubbleShape {
    if (message.isControl) return BubbleShape.Single
    val withPrev = prev != null && !prev.isControl && prev.senderId == message.senderId &&
        prev.asChannel == message.asChannel && message.time - prev.time < GROUP_GAP_MS
    val withNext = next != null && !next.isControl && next.senderId == message.senderId &&
        next.asChannel == message.asChannel && next.time - message.time < GROUP_GAP_MS
    return when {
        !withPrev && !withNext -> BubbleShape.Single
        !withPrev -> BubbleShape.Top
        !withNext -> BubbleShape.Bottom
        else -> BubbleShape.Middle
    }
}

/**
 * The full-width row and the bubble inside it. The overlay re-renders the row, so it
 * needs both: the row to place it and the bubble for the scale pivot.
 */
class BubbleBounds(val row: Rect, val bubble: Rect)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageBubble(
    message: ChatMessage,
    prev: ChatMessage?,
    next: ChatMessage?,
    myId: Long,
    chatType: String,
    otherReadTime: Long,
    maxBubbleWidth: Dp,
    chatId: Long = 0L,
    uploadProgress: List<Float>? = null,
    onMediaTap: (ChatMessage, Int, Rect?) -> Unit = { _, _, _ -> },
    onSenderTap: (Long) -> Unit = {},
    onFailedTap: (ChatMessage) -> Unit = {},
    onLongPress: (ChatMessage, BubbleBounds, Offset) -> Unit = { _, _, _ -> },
    onTap: (ChatMessage) -> Unit = {},
    onDoubleTap: ((ChatMessage) -> Unit)? = null,
    onReactionTap: (ChatMessage, String) -> Unit = { _, _ -> },
    onReplyTap: (ChatMessage, ReplyPreview) -> Unit = { _, _ -> },
    onStoryReplyTap: (ChatMessage, StoryReply) -> Unit = { _, _ -> },
    onForwardedTap: (ChatMessage, ForwardedFrom) -> Unit = { _, _ -> },
    onTextTarget: (TextTarget) -> Unit = {},
    onInlineButton: (ChatMessage, InlineKeyboard, InlineButton) -> Unit = { _, _, _ -> },
    onFileDownload: (ChatMessage, FileAttach) -> Unit = { _, _ -> },
    voicePlayback: VoicePlayback? = null,
    notePlayback: VideoNotePlayback? = null,
    noteMaxWidth: Dp = maxBubbleWidth,
    onNoteTap: (ChatMessage, MediaAttach) -> Unit = { _, _ -> },
    onStickerTap: (StickerAttach) -> Unit = {},
    selected: Boolean = false,
    highlighted: Boolean = false,
    identity: String = message.id,
    hidden: Boolean = false,
    onBubbleBounds: ((Rect) -> Unit)? = null,
    onRowBounds: ((Rect) -> Unit)? = null,
    drawFill: Boolean = true,
    commentCounts: CommentCounts? = null,
    onCommentsTap: (ChatMessage) -> Unit = {},
    channelAuthor: ChannelAuthor? = null,
    onCancelUpload: ((ChatMessage) -> Unit)? = null,
) {
    val author = channelAuthor?.takeIf { message.asChannel }
    val senderTap: (Long) -> Unit = if (author != null) { _ -> } else onSenderTap
    CompositionLocalProvider(LocalChannelAuthor provides author) {
        MessageBubbleBody(
            message = message,
            prev = prev,
            next = next,
            myId = myId,
            chatType = chatType,
            otherReadTime = otherReadTime,
            maxBubbleWidth = maxBubbleWidth,
            chatId = chatId,
            uploadProgress = uploadProgress,
            onMediaTap = onMediaTap,
            onSenderTap = senderTap,
            onFailedTap = onFailedTap,
            onLongPress = onLongPress,
            onTap = onTap,
            onDoubleTap = onDoubleTap,
            onReactionTap = onReactionTap,
            onReplyTap = onReplyTap,
            onStoryReplyTap = onStoryReplyTap,
            onForwardedTap = onForwardedTap,
            onTextTarget = onTextTarget,
            onInlineButton = onInlineButton,
            onFileDownload = onFileDownload,
            voicePlayback = voicePlayback,
            notePlayback = notePlayback,
            noteMaxWidth = noteMaxWidth,
            onNoteTap = onNoteTap,
            onStickerTap = onStickerTap,
            selected = selected,
            highlighted = highlighted,
            identity = identity,
            hidden = hidden,
            onBubbleBounds = onBubbleBounds,
            onRowBounds = onRowBounds,
            drawFill = drawFill,
            commentCounts = commentCounts,
            onCommentsTap = onCommentsTap,
            channelAuthor = channelAuthor,
            onCancelUpload = onCancelUpload,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubbleBody(
    message: ChatMessage,
    onCancelUpload: ((ChatMessage) -> Unit)?,
    prev: ChatMessage?,
    next: ChatMessage?,
    myId: Long,
    chatType: String,
    otherReadTime: Long,
    maxBubbleWidth: Dp,
    chatId: Long = 0L,
    uploadProgress: List<Float>? = null,
    onMediaTap: (ChatMessage, Int, Rect?) -> Unit = { _, _, _ -> },
    onSenderTap: (Long) -> Unit = {},
    onFailedTap: (ChatMessage) -> Unit = {},
    onLongPress: (ChatMessage, BubbleBounds, Offset) -> Unit = { _, _, _ -> },
    onTap: (ChatMessage) -> Unit = {},
    onDoubleTap: ((ChatMessage) -> Unit)? = null,
    onReactionTap: (ChatMessage, String) -> Unit = { _, _ -> },
    onReplyTap: (ChatMessage, ReplyPreview) -> Unit = { _, _ -> },
    onStoryReplyTap: (ChatMessage, StoryReply) -> Unit = { _, _ -> },
    onForwardedTap: (ChatMessage, ForwardedFrom) -> Unit = { _, _ -> },
    onTextTarget: (TextTarget) -> Unit = {},
    onInlineButton: (ChatMessage, InlineKeyboard, InlineButton) -> Unit = { _, _, _ -> },
    onFileDownload: (ChatMessage, FileAttach) -> Unit = { _, _ -> },
    voicePlayback: VoicePlayback? = null,
    notePlayback: VideoNotePlayback? = null,
    noteMaxWidth: Dp = maxBubbleWidth,
    onNoteTap: (ChatMessage, MediaAttach) -> Unit = { _, _ -> },
    onStickerTap: (StickerAttach) -> Unit = {},
    selected: Boolean = false,
    highlighted: Boolean = false,
    identity: String = message.id,
    hidden: Boolean = false,
    onBubbleBounds: ((Rect) -> Unit)? = null,
    onRowBounds: ((Rect) -> Unit)? = null,
    drawFill: Boolean = true,
    commentCounts: CommentCounts? = null,
    onCommentsTap: (ChatMessage) -> Unit = {},
    channelAuthor: ChannelAuthor? = null,
) {

    val cs = MaterialTheme.colorScheme

    val control = message.control
    if (control != null) {
        val text = controlText(control)
        if (text.isEmpty()) return
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.surfaceContainerHighest.copy(alpha = 0.6f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(
                    text = text,
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 14.4.sp,
                    fontStyle = FontStyle.Italic,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    val isMe = message.senderId == myId
    val shape = shapeOf(message, prev, next)
    val isDark = cs.onSurface.luminance() > 0.5f
    val textColor = if (isDark) Color.White else Color.Black
    val dimColor = textColor.copy(alpha = 0.7f)

    val corners = BubbleCorners.of(shape, isMe, AppearanceConfig.bubbleRadius, AppearanceConfig.bubbleBehavior).toShape()

    val topMargin = when (shape) {
        BubbleShape.Top -> 6.dp
        BubbleShape.Single -> 4.dp
        else -> 1.dp
    }
    val bottomMargin = if (shape == BubbleShape.Single) 4.dp else 1.dp

    val isGroup = chatType == "CHAT"
    val showAvatarSlot = !isMe && isGroup
    val startsRun = shape == BubbleShape.Top || shape == BubbleShape.Single
    val endsRun = shape == BubbleShape.Bottom || shape == BubbleShape.Single
    val showAvatar = showAvatarSlot && endsRun
    val showSenderName = (showAvatarSlot || (isMe && channelAuthor != null)) && startsRun

    val isRoundNote = message.media.size == 1 && message.media.first().isNote
    val sticker = message.sticker
    val jumboAnimoji = remember(message.text, message.formats, message.encryption) { jumboAnimojiOf(message) }
    val bubbleless = commentCounts == null && (isRoundNote || sticker != null || jumboAnimoji != null)
    val coordinates = remember(identity) { BubbleCoordinates() }
    val targets = remember(message.id) { BubbleTapTargets() }
    val currentDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentMessage by rememberUpdatedState(message)
    /**
     * The row's gesture is keyed on the message's id, so it keeps the callbacks and message of its
     * first composition: an edited text or a reaction put on since reached the menu as it was.
     */
    val rowLongPress by rememberUpdatedState(onLongPress)
    val rowTap by rememberUpdatedState(onTap)
    val rowReplyTap by rememberUpdatedState(onReplyTap)
    val rowStoryReplyTap by rememberUpdatedState(onStoryReplyTap)
    val rowForwardedTap by rememberUpdatedState(onForwardedTap)
    val rowSenderTap by rememberUpdatedState(onSenderTap)
    val nameShown by rememberUpdatedState(showSenderName)
    val rowTextTarget by rememberUpdatedState(onTextTarget)

    val tint by animateColorAsState(
        targetValue = when {
            selected -> cs.primary.copy(alpha = 0.12f)
            highlighted -> cs.primary.copy(alpha = 0.20f)
            else -> Color.Transparent
        },
        animationSpec = tween(if (highlighted) 160 else 420),
        label = "bubbleTint",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned {
                coordinates.row = it
                onRowBounds?.invoke(it.unclippedBounds())
            }
            .background(tint)
            .pointerInput(message.id, onDoubleTap != null) {
                detectTapGestures(
                    onDoubleTap = if (onDoubleTap != null) {
                        { currentDoubleTap?.invoke(currentMessage) }
                    } else {
                        null
                    },
                    onLongPress = { local ->
                        val bounds = coordinates.bounds()
                        rowLongPress(
                            currentMessage,
                            bounds,
                            bounds.row.topLeft + local,
                        )
                    },
                    onTap = { local ->
                        val point = (coordinates.row?.takeIf { it.isAttached }?.unclippedBounds()?.topLeft ?: Offset.Zero) + local
                        val tapped = currentMessage
                        val reply = tapped.reply
                        val preview = tapped.linkPreview
                        val from = tapped.forwarded
                        when {
                            nameShown && targets.sender.contains(point) ->
                                rowSenderTap(tapped.senderId)
                            reply != null && targets.quote.contains(point) ->
                                rowReplyTap(tapped, reply)
                            tapped.storyReply != null && targets.quote.contains(point) ->
                                rowStoryReplyTap(tapped, tapped.storyReply)
                            from != null && targets.forwarded.contains(point) ->
                                rowForwardedTap(tapped, from)
                            preview != null && targets.card.contains(point) ->
                                rowTextTarget(TextTarget.Url(preview.url))
                            else -> {
                                val target = targets.targetAt(point)
                                if (target != null) rowTextTarget(target) else rowTap(tapped)
                            }
                        }
                    },
                )
            }
            .padding(start = 8.dp, end = 8.dp, top = topMargin, bottom = bottomMargin),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (showAvatarSlot) {
            if (showAvatar) {
                SenderAvatar(message.senderId, onTap = { onSenderTap(message.senderId) })
            } else {
                Spacer(Modifier.size(30.dp))
            }
            Spacer(Modifier.width(8.dp))
        }
        if (isMe && message.sending && channelAuthor != null && onCancelUpload != null &&
            message.file == null && message.media.isEmpty()
        ) {
            val cancel = stringResource(R.string.chat_info_action_cancel)
            IconButton(onClick = { onCancelUpload(message) }, modifier = Modifier.align(Alignment.CenterVertically)) {
                SymbolIcon(Symbols.close, cs.onSurfaceVariant, Modifier.clearAndSetSemantics { contentDescription = cancel })
            }
        }
        Column(
            modifier = Modifier
                .onGloballyPositioned {
                    coordinates.bubble = it
                    onBubbleBounds?.invoke(it.unclippedBounds())
                }
                .graphicsLayer { if (hidden) alpha = 0f },
            horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
        ) {
            BubbleWithKeyboard(
                keyboard = message.keyboard,
                buttons = { keyboard ->
                    InlineKeyboardRows(keyboard) { onInlineButton(message, keyboard, it) }
                },
            ) {
            BubbleBody(
                counts = commentCounts,
                message = message,
                outgoing = isMe,
                onCommentsTap = onCommentsTap,
                onLongPress = { point -> onLongPress(message, coordinates.bounds(), point) },
                modifier = Modifier
                    .widthIn(max = if (isRoundNote) noteMaxWidth else maxBubbleWidth)
                    .clip(if (bubbleless) RoundedCornerShape(0.dp) else corners)
                    .let { if (message.failed) it.clickableNoRipple { onFailedTap(message) } else it }
                    .background(
                        when {
                            bubbleless || !drawFill -> Color.Transparent
                            isMe -> cs.primaryContainer
                            else -> cs.surfaceContainerHighest
                        },
                    ),
            ) {
                if (message.reply == null && message.storyReply != null) {
                    StoryReplyQuote(message.storyReply, myId, isMe, textColor, onBounds = { targets.quote = it })
                }
                val call = message.call
                if (call != null) {
                    CallContent(
                        call = call,
                        message = message,
                        isMe = isMe,
                        textColor = textColor,
                        dimColor = dimColor,
                    )
                } else if (isRoundNote) {
                    val note = message.media.first()
                    Column(horizontalAlignment = if (isMe) Alignment.End else Alignment.Start) {
                        if (showSenderName) {
                            SenderName(
                                message.senderId,
                                Modifier
                                    .onGloballyPositioned { targets.sender = it.unclippedBounds() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        message.forwarded?.let { from ->
                            Box(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                                ForwardedHeader(from, dimColor, onBounds = { targets.forwarded = it })
                            }
                        }
                        VideoNoteContent(
                            message = message,
                            chatId = chatId,
                            note = note,
                            isMe = isMe,
                            textColor = textColor,
                            dimColor = dimColor,
                            otherReadTime = otherReadTime,
                            widthLimit = noteMaxWidth,
                            playback = notePlayback,
                            uploading = if (message.sending) uploadProgress?.slot(0) ?: 0f else null,
                            onTap = { onNoteTap(message, note) },
                            onFailedTap = if (message.failed) { { onFailedTap(message) } } else null,
                            onLongPress = { point ->
                                onLongPress(message, coordinates.bounds(), point)
                            },
                        )
                    }
                } else if (jumboAnimoji != null) {
                    Column(horizontalAlignment = if (isMe) Alignment.End else Alignment.Start) {
                        if (showSenderName) {
                            SenderName(
                                message.senderId,
                                Modifier
                                    .onGloballyPositioned { targets.sender = it.unclippedBounds() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        JumboAnimojiContent(
                            urls = jumboAnimoji,
                            fallback = message.text,
                            message = message,
                            isMe = isMe,
                            otherReadTime = otherReadTime,
                            onLongPress = { point -> onLongPress(message, coordinates.bounds(), point) },
                        )
                    }
                } else if (sticker != null) {
                    Column(horizontalAlignment = if (isMe) Alignment.End else Alignment.Start) {
                        if (showSenderName) {
                            SenderName(
                                message.senderId,
                                Modifier
                                    .onGloballyPositioned { targets.sender = it.unclippedBounds() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        message.forwarded?.let { from ->
                            Box(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                                ForwardedHeader(from, dimColor, onBounds = { targets.forwarded = it })
                            }
                        }
                        StickerContent(
                            sticker = sticker,
                            message = message,
                            isMe = isMe,
                            otherReadTime = otherReadTime,
                            onTap = { if (message.failed) onFailedTap(message) else onStickerTap(sticker) },
                            onLongPress = { point -> onLongPress(message, coordinates.bounds(), point) },
                        )
                    }
                } else if (message.poll != null) {
                    PollContent(
                        attach = message.poll,
                        message = message,
                        chatId = chatId,
                        myId = myId,
                        isMe = isMe,
                        showSenderName = showSenderName,
                        textColor = textColor,
                        dimColor = dimColor,
                        otherReadTime = otherReadTime,
                        onSenderTap = onSenderTap,
                        onLongPress = { point -> onLongPress(message, coordinates.bounds(), point) },
                    )
                } else if (message.contact != null) {
                    ContactCardContent(
                        contact = message.contact,
                        message = message,
                        myId = myId,
                        isMe = isMe,
                        showSenderName = showSenderName,
                        textColor = textColor,
                        dimColor = dimColor,
                        otherReadTime = otherReadTime,
                        onSenderTap = onSenderTap,
                        onOpenProfile = onSenderTap,
                        onLongPress = { point -> onLongPress(message, coordinates.bounds(), point) },
                    )
                } else if (message.location != null) {
                    LocationContent(
                        location = message.location,
                        message = message,
                        isMe = isMe,
                        showSenderName = showSenderName,
                        textColor = textColor,
                        dimColor = dimColor,
                        otherReadTime = otherReadTime,
                        onSenderTap = onSenderTap,
                        onLongPress = { point -> onLongPress(message, coordinates.bounds(), point) },
                    )
                } else if (message.voice != null && voicePlayback != null) {
                    VoiceContent(
                        voice = message.voice,
                        message = message,
                        chatId = chatId,
                        isMe = isMe,
                        showSenderName = showSenderName,
                        textColor = textColor,
                        dimColor = dimColor,
                        otherReadTime = otherReadTime,
                        playback = voicePlayback,
                        uploading = if (message.sending) uploadProgress?.average()?.toFloat() ?: 0f else null,
                        onFailedTap = if (message.failed) { { onFailedTap(message) } } else null,
                        onSenderTap = onSenderTap,
                    )
                } else if (message.file != null) {
                    FileContent(
                        file = message.file,
                        message = message,
                        chatId = chatId,
                        isMe = isMe,
                        showSenderName = showSenderName,
                        textColor = textColor,
                        dimColor = dimColor,
                        otherReadTime = otherReadTime,
                        uploadProgress = uploadProgress?.slot(0),
                        onCancelUpload = onCancelUpload,
                        onFailedTap = onFailedTap,
                        onSenderTap = onSenderTap,
                        onDownload = onFileDownload,
                        onLongPress = { point ->
                            onLongPress(message, coordinates.bounds(), point)
                        },
                    )
                } else if (message.media.isNotEmpty()) {
                    MediaContent(
                        message = message,
                        uploadProgress = uploadProgress,
                        isMe = isMe,
                        showSenderName = showSenderName,
                        textColor = textColor,
                        dimColor = dimColor,
                        otherReadTime = otherReadTime,
                        maxBubbleWidth = maxBubbleWidth,
                        targets = targets,
                        onMediaTap = when {
                            message.failed -> { failed, _, _ -> onFailedTap(failed) }
                            message.sending && onCancelUpload != null -> { row, _, _ -> onCancelUpload(row) }
                            else -> onMediaTap
                        },
                        onMediaLongPress = { point ->
                            onLongPress(message, coordinates.bounds(), point)
                        },
                        onSenderTap = onSenderTap,
                    )
                } else {
                    TextContent(
                        message = message,
                        isMe = isMe,
                        showSenderName = showSenderName,
                        shape = shape,
                        textColor = textColor,
                        dimColor = dimColor,
                        otherReadTime = otherReadTime,
                        myId = myId,
                        onSenderTap = onSenderTap,
                        targets = targets,
                    )
                }
            }
            }
            if (message.reactions.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                ReactionChips(
                    reactions = message.reactions,
                    yourReaction = message.yourReaction,
                    maxWidth = maxBubbleWidth,
                    onTap = { onReactionTap(message, it) },
                )
            }
        }
    }
}

/**
 * The keyboard sits under the bubble and matches its width, so the buttons never stretch past
 * a short message. The bubble is measured first and its width becomes the keyboard's.
 */
@Composable
private fun BubbleWithKeyboard(
    keyboard: InlineKeyboard?,
    buttons: @Composable (InlineKeyboard) -> Unit,
    bubble: @Composable () -> Unit,
) {
    if (keyboard == null) {
        bubble()
        return
    }
    Layout(contents = listOf(bubble, { buttons(keyboard) })) { (top, bottom), constraints ->
        val bubblePlaceable = top.first().measure(constraints)
        val keyboardPlaceable = bottom.first().measure(
            constraints.copy(minWidth = bubblePlaceable.width, maxWidth = bubblePlaceable.width),
        )
        layout(bubblePlaceable.width, bubblePlaceable.height + keyboardPlaceable.height) {
            bubblePlaceable.place(0, 0)
            keyboardPlaceable.place(0, bubblePlaceable.height)
        }
    }
}

@Composable
private fun InlineKeyboardRows(keyboard: InlineKeyboard, onPress: (InlineButton) -> Unit) {
    Column(Modifier.padding(top = 4.dp)) {
        keyboard.rows.forEach { row ->
            Row(Modifier.padding(bottom = 4.dp)) {
                row.forEachIndexed { index, button ->
                    if (index > 0) Spacer(Modifier.width(4.dp))
                    InlineKeyboardButton(button, Modifier.weight(1f)) { onPress(button) }
                }
            }
        }
    }
}

@Composable
private fun InlineKeyboardButton(
    button: InlineButton,
    modifier: Modifier = Modifier,
    onPress: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val trailing = when (button.kind) {
        InlineButtonKind.Link -> Symbols.open_in_new
        InlineButtonKind.OpenApp -> Symbols.chevron_right
        else -> null
    }
    val isClipboard = button.kind == InlineButtonKind.Clipboard
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(cs.primary.copy(alpha = 0.12f))
            .clickableNoRipple(onPress),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isClipboard) 26.dp else 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = button.text,
                color = cs.primary,
                fontSize = 14.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.W600,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (trailing != null) {
                Spacer(Modifier.width(4.dp))
                SymbolIcon(trailing, color = cs.primary, size = 16.dp)
            }
        }
        if (isClipboard) {
            SymbolIcon(
                Symbols.content_copy,
                color = cs.primary.copy(alpha = 0.85f),
                size = 15.dp,
                weight = 500,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 8.dp),
            )
        }
    }
}

/**
 * Wraps inside the bubble width; a busy channel post can carry a dozen of these. Each is the
 * server's still picture; a reaction the account has just put on plays the server's effect
 * once (Telegram's), which is why the previous own reaction is remembered — one that was
 * already there when the row appeared stays still.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReactionChips(
    reactions: List<MessageReaction>,
    yourReaction: String?,
    maxWidth: Dp,
    onTap: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var previous by remember { mutableStateOf(yourReaction) }
    val justReacted = remember { mutableStateListOf<String>() }
    LaunchedEffect(yourReaction) {
        if (yourReaction != null && yourReaction != previous) justReacted += yourReaction
        previous = yourReaction
    }
    FlowRow(
        modifier = Modifier.widthIn(max = maxWidth),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        reactions.forEach { reaction ->
            val mine = reaction.emoji == yourReaction
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (mine) cs.primaryContainer else cs.surfaceContainerHighest)
                    .clickableNoRipple { onTap(reaction.emoji) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimojiGlyph(
                    reaction.emoji,
                    size = 18.dp,
                    motion = if (mine && reaction.emoji in justReacted) AnimojiMotion.PlayOnce else AnimojiMotion.Still,
                )
                if (reaction.count > 1) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = reaction.count.toString(),
                        color = if (mine) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.W600,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

private class BubbleCoordinates {
    var row: LayoutCoordinates? = null
    var bubble: LayoutCoordinates? = null

    fun bounds() = BubbleBounds(
        row?.takeIf { it.isAttached }?.unclippedBounds() ?: Rect.Zero,
        bubble?.takeIf { it.isAttached }?.unclippedBounds() ?: Rect.Zero,
    )
}

/**
 * What the row needs to tell a tap on a quote, a link or a preview card from a tap on the
 * message. The row owns the only gesture handler, so the pieces report themselves here.
 */
internal class BubbleTapTargets {
    var quote = Rect.Zero
    var forwarded = Rect.Zero
    var card = Rect.Zero
    var sender = Rect.Zero
    var paragraphs: List<TextRegion> = emptyList()

    fun targetAt(point: Offset): TextTarget? =
        paragraphs.firstNotNullOfOrNull { it.targetAt(point) }
}

@Composable
private fun TextContent(
    message: ChatMessage,
    isMe: Boolean,
    showSenderName: Boolean,
    shape: BubbleShape,
    textColor: Color,
    dimColor: Color,
    otherReadTime: Long,
    myId: Long,
    onSenderTap: (Long) -> Unit,
    targets: BubbleTapTargets,
) {
    val unreadable = message.encryption == MessageEncryption.WrongKey
    val body = if (unreadable) {
        stringResource(R.string.chat_encryption_wrong_key)
    } else {
        message.text.ifEmpty { message.attachPreview?.label().orEmpty() }
    }
    val bodyColor = if (unreadable) MaterialTheme.colorScheme.error else textColor
    val paragraphs = rememberFormattedBody(
        text = body,
        formats = if (unreadable) emptyList() else message.formats,
        accent = MaterialTheme.colorScheme.primary,
        baseColor = textColor,
    )
    targets.paragraphs = remember(paragraphs) { paragraphs.map { TextRegion() } }
    val italic = message.text.isEmpty()
    val preview = message.linkPreview
    MetaLastColumn(
        Modifier.padding(
            horizontal = 14.dp,
            vertical = if (shape == BubbleShape.Middle) 6.dp else 10.dp,
        ),
    ) {
        if (showSenderName) {
            SenderName(
                message.senderId,
                Modifier
                    .onGloballyPositioned { targets.sender = it.unclippedBounds() }
                    .padding(bottom = 2.dp),
            )
        }
        message.reply?.let { reply ->
            ReplyQuote(reply, isMe, myId, textColor, onBounds = { targets.quote = it })
            Spacer(Modifier.height(4.dp))
        }
        message.forwarded?.let { from ->
            ForwardedHeader(from, dimColor, onBounds = { targets.forwarded = it })
            Spacer(Modifier.height(2.dp))
        }
        if (preview == null) {
            val lastLine = remember(paragraphs) { LayoutRef<TextLayoutResult?>(null) }
            InlineMeta(lastLine) {
                MessageBody(paragraphs, targets, bodyColor, italic, lastLine = lastLine)
                TimeAndStatus(message, isMe, dimColor, otherReadTime)
            }
        } else {
            if (paragraphs.isNotEmpty()) {
                MessageBody(paragraphs, targets, bodyColor, italic)
                Spacer(Modifier.height(6.dp))
            }
            LinkPreviewCard(
                preview = preview,
                isMe = isMe,
                textColor = textColor,
                dimColor = dimColor,
                onBounds = { targets.card = it },
            )
            Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.End) {
                TimeAndStatus(message, isMe, dimColor, otherReadTime)
            }
        }
    }
}

/**
 * A column whose last child — the line holding the time and ticks — is at least as wide as the
 * widest child above it, so the time sits at the bubble's right edge under a longer name or quote.
 */
@Composable
private fun MetaLastColumn(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0)
        val head = measurables.dropLast(1).map { it.measure(loose) }
        val widest = maxOf(head.maxOfOrNull { it.width } ?: 0, constraints.minWidth).coerceAtMost(constraints.maxWidth)
        val last = measurables.lastOrNull()?.measure(constraints.copy(minWidth = widest))
        val width = maxOf(widest, last?.width ?: 0)
        val height = head.sumOf { it.height } + (last?.height ?: 0)
        layout(width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            var y = 0
            head.forEach { it.place(0, y); y += it.height }
            last?.place(0, y)
        }
    }
}

@Composable
private fun MessageBody(
    paragraphs: List<FormattedParagraph>,
    targets: BubbleTapTargets,
    textColor: Color,
    italic: Boolean,
    modifier: Modifier = Modifier,
    lastLine: LayoutRef<TextLayoutResult?>? = null,
) {
    Column(modifier) {
        paragraphs.forEachIndexed { index, paragraph ->
            if (index > 0) Spacer(Modifier.height(4.dp))
            val region = targets.paragraphs[index]
            if (paragraph.quote) {
                QuoteParagraph(textColor) { inner ->
                    MessageParagraph(paragraph, region, textColor, italic, inner)
                }
            } else {
                MessageParagraph(paragraph, region, textColor, italic, lastLine = lastLine.takeIf { index == paragraphs.lastIndex })
            }
        }
    }
}

@Composable
private fun MessageParagraph(
    paragraph: FormattedParagraph,
    region: TextRegion,
    textColor: Color,
    italic: Boolean,
    modifier: Modifier = Modifier,
    lastLine: LayoutRef<TextLayoutResult?>? = null,
) {
    region.targets = paragraph.targets
    Text(
        text = paragraph.text,
        color = textColor,
        fontSize = BodyFontSize,
        lineHeight = BodyLineHeight,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        inlineContent = remember(paragraph) { paragraph.inlineContent() },
        onTextLayout = {
            if (paragraph.targets.isNotEmpty()) region.layout = it
            lastLine?.value = it
        },
        modifier = if (paragraph.targets.isEmpty()) modifier else modifier.onGloballyPositioned {
            region.coordinates = it
        },
    )
}

/**
 * The text and its time, as Telegram lays them out: the text takes the whole width, and the time
 * sits on its last line when there is room to its right, else on a line of its own at the right.
 * [lastLine] is the last paragraph's layout, written while the text is measured; a quote or a
 * right-to-left paragraph at the end leaves it empty and the time goes below.
 */
@Composable
private fun InlineMeta(
    lastLine: LayoutRef<TextLayoutResult?>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    Layout(content, modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0)
        val body = measurables[0].measure(loose)
        val meta = measurables[1].measure(loose)
        val line = lastLine.value?.takeIf { it.lineCount > 0 && it.size.width <= body.width }
        val lastRight = line?.takeIf {
            it.getParagraphDirection(it.getLineStart(it.lineCount - 1)) == ResolvedTextDirection.Ltr
        }?.getLineRight(line.lineCount - 1)?.let { kotlin.math.ceil(it).toInt() }
        val inline = lastRight != null && lastRight + gap + meta.width <= constraints.maxWidth
        val width = maxOf(
            body.width,
            if (inline) lastRight!! + gap + meta.width else meta.width,
            constraints.minWidth,
        ).coerceAtMost(constraints.maxWidth)
        val height = if (inline) maxOf(body.height, meta.height) else body.height + meta.height
        layout(width, height) {
            body.place(0, 0)
            meta.place(width - meta.width, height - meta.height)
        }
    }
}

@Composable
internal fun TimeAndStatus(
    message: ChatMessage,
    isMe: Boolean,
    dimColor: Color,
    otherReadTime: Long,
    onMedia: Boolean = false,
) {
    val postViews = LocalPostViews.current?.takeIf { !message.isControl && !message.sending && !message.failed }
    if (postViews != null) LaunchedEffect(message.id) { postViews.want(message.id) }
    Row(verticalAlignment = Alignment.Bottom) {
        postViews?.of(message.id)?.let { views -> PostViewsMark(views, dimColor) }
        if (message.encryption == MessageEncryption.Decrypted) {
            SymbolIcon(
                Symbols.lock,
                color = dimColor,
                size = 11.dp,
                fill = true,
                weight = 700,
                modifier = Modifier.padding(bottom = 2.dp),
            )
            Spacer(Modifier.width(3.dp))
        }
        Text(
            text = if (message.edited) {
                stringResource(R.string.chat_message_edited_at, formatClock(message.time))
            } else {
                formatClock(message.time)
            },
            color = dimColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            modifier = Modifier.padding(bottom = 2.dp),
        )
        if (isMe) {
            Spacer(Modifier.width(4.dp))
            OutgoingStatusIcon(message, otherReadTime, dimColor, onMedia)
        }
    }
}

// ---- media (Telegram-style) ----

@Composable
private fun MediaContent(
    message: ChatMessage,
    uploadProgress: List<Float>?,
    isMe: Boolean,
    showSenderName: Boolean,
    textColor: Color,
    dimColor: Color,
    otherReadTime: Long,
    maxBubbleWidth: Dp,
    targets: BubbleTapTargets,
    onMediaTap: (ChatMessage, Int, Rect?) -> Unit,
    onMediaLongPress: (Offset) -> Unit,
    onSenderTap: (Long) -> Unit,
) {
    val hasCaption = message.text.isNotEmpty()
    Column(Modifier.width(mediaWidth(message.media, maxBubbleWidth, hasCaption))) {
        if (showSenderName) {
            SenderName(
                message.senderId,
                Modifier
                    .onGloballyPositioned { targets.sender = it.unclippedBounds() }
                    .padding(start = 12.dp, top = 6.dp, end = 12.dp, bottom = 2.dp),
            )
        }
        message.forwarded?.let { from ->
            Box(
                Modifier.padding(
                    start = 12.dp,
                    top = if (showSenderName) 0.dp else 6.dp,
                    end = 12.dp,
                    bottom = 4.dp,
                ),
            ) {
                ForwardedHeader(from, dimColor, onBounds = { targets.forwarded = it })
            }
        }
        Box {
            val progress = if (message.sending) uploadProgress.orEmpty() else null
            MediaGrid(message, maxBubbleWidth, hasCaption, progress, onMediaTap, onMediaLongPress)
            if (!hasCaption) {
                MediaMetaChip(
                    message = message,
                    isMe = isMe,
                    otherReadTime = otherReadTime,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                )
            }
        }
        if (hasCaption) {
            val caption = rememberFormattedBody(
                text = message.text,
                formats = message.formats,
                accent = MaterialTheme.colorScheme.primary,
                baseColor = textColor,
            )
            targets.paragraphs = remember(caption) { caption.map { TextRegion() } }
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                val lastLine = remember(caption) { LayoutRef<TextLayoutResult?>(null) }
                InlineMeta(lastLine, Modifier.fillMaxWidth()) {
                    MessageBody(caption, targets, textColor, italic = false, lastLine = lastLine)
                    TimeAndStatus(message, isMe, dimColor, otherReadTime)
                }
            }
        }
    }
}

@Composable
private fun MediaGrid(
    message: ChatMessage,
    maxBubbleWidth: Dp,
    captioned: Boolean,
    uploadProgress: List<Float>?,
    onMediaTap: (ChatMessage, Int, Rect?) -> Unit,
    onMediaLongPress: (Offset) -> Unit,
) {
    val media = message.media
    when {
        media.size == 1 -> {
            val m = media.first()
            val (w, h) = singleMediaSize(m, maxBubbleWidth, captioned)
            MediaTile(
                media = m,
                messageId = message.id,
                autoplay = !message.sending && !message.failed,
                uploading = uploadProgress?.slot(0),
                modifier = Modifier
                    .size(w, h)
                    .let { if (m.isNote) it.clip(CircleShape) else it },
                onLongPress = onMediaLongPress,
                onTap = { bounds -> onMediaTap(message, 0, bounds) },
            )
        }
        else -> {
            val layout = albumLayout(media)
            val scale = maxBubbleWidth / AlbumMosaic.WIDTH
            Box(Modifier.size(scale * layout.width, scale * layout.height)) {
                layout.tiles.forEachIndexed { index, tile ->
                    val m = media.getOrNull(index) ?: return@forEachIndexed
                    val gap = AlbumGap / 2
                    val left = if (tile.x > 0f) gap else 0.dp
                    val top = if (tile.y > 0f) gap else 0.dp
                    val right = if (tile.x + tile.width < layout.width - 0.5f) gap else 0.dp
                    val bottom = if (tile.y + tile.height < layout.height - 0.5f) gap else 0.dp
                    MediaTile(
                        media = m,
                        messageId = message.id,
                        autoplay = !message.sending && !message.failed,
                        uploading = uploadProgress?.slot(index),
                        modifier = Modifier
                            .offset(scale * tile.x + left, scale * tile.y + top)
                            .size(scale * tile.width - left - right, scale * tile.height - top - bottom),
                        onLongPress = onMediaLongPress,
                        onTap = { bounds -> onMediaTap(message, index, bounds) },
                    )
                }
            }
        }
    }
}

/**
 * One picture of a media message. With auto-download off for its kind, a picture that is not
 * already on the device is not fetched: the blurred preview stays under the original's 48 dp
 * download button, and a tap on the tile fetches it instead of opening the viewer.
 *
 * A short video or a GIF plays in the tile by itself, muted ([AutoplaySurface]), where its
 * autoplay switch and its auto-download allow; the play badge fades away meanwhile and the
 * video's length gains the original's crossed-out speaker.
 */
@Composable
private fun MediaTile(
    media: MediaAttach,
    messageId: String,
    autoplay: Boolean,
    uploading: Float?,
    modifier: Modifier,
    onLongPress: (Offset) -> Unit,
    onTap: (Rect?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val mainUrl = if (media.kind == MediaKind.PHOTO) media.url else media.thumbnailUrl
    val remote = mainUrl?.startsWith("http") == true
    val allowed = !remote || MediaAutoDownload.allows(media)
    var withheld by remember(mainUrl, allowed) { mutableStateOf(false) }
    var loaded by remember(mainUrl) { mutableStateOf(false) }
    var previewGone by remember(mainUrl) { mutableStateOf(false) }
    if (loaded && !previewGone) {
        LaunchedEffect(Unit) {
            delay(PREVIEW_DROP_MILLIS)
            previewGone = true
        }
    }
    Box(
        modifier
            .tapWithBounds(onLongPress) { bounds -> if (withheld) MediaAutoDownload.load(media) else onTap(bounds) }
            .background(cs.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (media.previewBytes != null && !previewGone) {
            AsyncImage(
                model = media.previewBytes,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(PREVIEW_BLUR, BlurredEdgeTreatment.Rectangle),
                contentScale = ContentScale.Crop,
            )
        }
        if (!mainUrl.isNullOrEmpty()) {
            AsyncImage(
                model = rememberMediaImage(mainUrl, media, network = allowed),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSuccess = {
                    withheld = false
                    loaded = true
                },
                onError = { if (!allowed) withheld = true },
            )
        } else if (!autoplay && media.kind == MediaKind.VIDEO && media.url != null) {
            val context = LocalContext.current
            val frame by produceState<android.graphics.Bitmap?>(null, media.url) {
                value = VideoProbe.frames(context, Uri.parse(media.url), listOf(0L), size = 512).firstOrNull()
            }
            frame?.let {
                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        } else if (media.previewBytes == null) {
            SymbolIcon(
                codepoint = if (media.kind == MediaKind.PHOTO) Symbols.image else Symbols.videocam,
                color = cs.onSurfaceVariant,
                size = 32.dp,
            )
        }
        val clip = remember(messageId, media) { AutoplayClip.of(messageId, media) }
        val moving = AutoplaySurface(clip, enabled = autoplay && uploading == null && allowed && !withheld)
        UploadProgressOverlay(uploading, Modifier.fillMaxSize(), cancellable = true)
        if (withheld) {
            Box(Modifier.size(48.dp).background(MediaScrim, CircleShape), contentAlignment = Alignment.Center) {
                SymbolIcon(Symbols.download, color = Color.White, size = 24.dp)
            }
        } else if (media.kind == MediaKind.VIDEO && uploading == null) {
            val badge by animateFloatAsState(if (moving) 0f else 1f, tween(200), label = "playBadge")
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .graphicsLayer { alpha = badge }
                    .background(MediaScrim, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.play_arrow, color = Color.White, size = 28.dp, fill = true)
            }
            if (media.durationMs > 0) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .background(MediaScrim, RoundedCornerShape(10.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatDuration(media.durationMs),
                        color = Color.White,
                        fontSize = 11.sp,
                        lineHeight = 13.2.sp,
                    )
                    if (moving) {
                        Spacer(Modifier.width(4.dp))
                        SymbolIcon(Symbols.volume_off, color = Color.White, size = 13.dp)
                    }
                }
            }
        }
        if (media.gifUrl != null && !withheld) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .background(MediaScrim, RoundedCornerShape(10.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(text = GIF_LABEL, color = Color.White, fontSize = 11.sp, lineHeight = 13.2.sp, fontWeight = FontWeight.W600)
            }
        }
    }
}

@Composable
internal fun MediaMetaChip(
    message: ChatMessage,
    isMe: Boolean,
    otherReadTime: Long,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(MediaScrim, RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        TimeAndStatus(
            message = message,
            isMe = isMe,
            dimColor = Color.White,
            otherReadTime = otherReadTime,
            onMedia = true,
        )
    }
}

/**
 * The media decides how wide the bubble is; a caption or a sender's name wraps inside that
 * width instead of stretching the bubble past the picture.
 */
private fun mediaWidth(media: List<MediaAttach>, maxBubbleWidth: Dp, captioned: Boolean): Dp =
    media.singleOrNull()?.let { singleMediaSize(it, maxBubbleWidth, captioned).first }
        ?: (maxBubbleWidth / AlbumMosaic.WIDTH * albumLayout(media).width)

private val AlbumGap = 2.dp

/** The blurred preview is a RenderEffect layer of its own; it goes once the photo has faded in over it. */
private const val PREVIEW_DROP_MILLIS = 300L
private const val GIF_LABEL = "GIF"
private val albumLayouts = android.util.LruCache<List<Float>, AlbumMosaic.Layout>(64)

/**
 * An album is laid out by its pieces' shapes (Telegram's mosaic) instead of a square grid; the
 * mosaic's units are scaled to the bubble's width. A piece whose size the server did not send
 * counts as square. Cached by shapes, since every bubble of the album asks twice.
 */
private fun albumLayout(media: List<MediaAttach>): AlbumMosaic.Layout {
    val ratios = media.map { if (it.width > 0 && it.height > 0) it.width.toFloat() / it.height else 1f }
    return albumLayouts.get(ratios) ?: AlbumMosaic.layout(ratios, AlbumUnitsPerDp).also { albumLayouts.put(ratios, it) }
}

/** Telegram measures the smallest piece against the screen's shorter side; a typical phone's is used. */
private const val AlbumUnitsPerDp = AlbumMosaic.WIDTH / 411f

/**
 * A tall picture is capped in height and so gets narrow; with a caption under it it is kept
 * at least [CaptionedMediaMinWidth] wide, as the original's `captionedMediaMinWidth`, and
 * cropped to fill, so the caption has room to be read.
 */
private fun singleMediaSize(m: MediaAttach, maxBubbleWidth: Dp, captioned: Boolean): Pair<Dp, Dp> {
    if (m.isNote) return 210.dp to 210.dp
    val aspect = if (m.width > 0 && m.height > 0) {
        m.width.toFloat() / m.height.toFloat()
    } else {
        4f / 3f
    }
    val minWidth = if (captioned) CaptionedMediaMinWidth else 160.dp
    var w = maxBubbleWidth
    var h = w / aspect
    if (h > 360.dp) {
        h = 360.dp
        w = minOf(maxOf(minWidth, h * aspect), maxBubbleWidth)
    }
    if (h < 96.dp) h = 96.dp
    return w to h
}

private val CaptionedMediaMinWidth = 200.dp

private fun formatDuration(ms: Long): String = formatDurationMillis(ms)

// ---- shared pieces ----

@Composable
internal fun SenderName(senderId: Long, modifier: Modifier = Modifier) {
    val channel = LocalChannelAuthor.current
    val self = LocalSelfAuthor.current?.takeIf { it.chatId == senderId }
    val colorKey = channel?.chatId ?: senderId
    Text(
        text = channel?.name
            ?: self?.name
            ?: observedContacts().get(senderId)?.name
            ?: stringResource(R.string.user_placeholder_name, senderId),
        color = SenderPalette[(colorKey % 8).toInt().let { if (it < 0) -it else it }],
        fontSize = 13.sp,
        lineHeight = 15.6.sp,
        fontWeight = FontWeight.W600,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Forward icon, the source avatar and its name — the original's `ForwardedHeader`. */
@Composable
private fun ForwardedHeader(
    from: ForwardedFrom,
    dimColor: Color,
    onBounds: (Rect) -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val contact = observedContacts().get(from.senderId)
    val name = from.name
        ?: contact?.name
        ?: when {
            from.isChannel -> stringResource(R.string.chat_forwarded_channel)
            from.senderId != 0L -> stringResource(R.string.user_placeholder_name, from.senderId)
            else -> stringResource(R.string.reply_quote_message)
        }
    val avatarUrl = from.avatarUrl ?: contact?.avatarUrl
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.onGloballyPositioned { onBounds(it.unclippedBounds()) },
    ) {
        SymbolIcon(Symbols.forward, color = dimColor, size = 14.dp)
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .avatarFill(name),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = name.firstOrNull()?.uppercase() ?: "?",
                color = AvatarFill.Letter,
                fontWeight = FontWeight.W600,
                fontSize = 9.sp,
                lineHeight = 10.8.sp,
            )
            if (!avatarUrl.isNullOrEmpty()) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = name,
            color = dimColor,
            fontSize = 12.sp,
            lineHeight = 14.4.sp,
            fontWeight = FontWeight.W500,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A call that happened, as a message: the original's `call_bubble.dart`. */
@Composable
private fun CallContent(
    call: CallAttach,
    message: ChatMessage,
    isMe: Boolean,
    textColor: Color,
    dimColor: Color,
) {
    val cs = MaterialTheme.colorScheme
    val accent = if (isMe) cs.onPrimaryContainer else cs.primary
    val iconColor = if (call.missed) cs.error else accent
    val icon = when {
        call.isGroup && !call.isVideo -> Symbols.groups
        call.isVideo -> Symbols.videocam
        else -> Symbols.call
    }
    val label = stringResource(
        when {
            call.isGroup -> if (call.isVideo) {
                R.string.chat_call_group_video
            } else {
                R.string.call_link_group_call
            }
            call.missed && isMe -> if (call.isVideo) {
                R.string.chat_call_canceled_video
            } else {
                R.string.chat_call_canceled
            }
            call.missed -> if (call.isVideo) {
                R.string.chat_call_missed_video
            } else {
                R.string.chat_call_missed
            }
            isMe -> if (call.isVideo) {
                R.string.chat_call_outgoing_video
            } else {
                R.string.chat_call_outgoing
            }
            else -> if (call.isVideo) R.string.chat_call_incoming_video else R.string.call_incoming
        },
    )
    val clock = formatClock(message.time)
    val subtitle = if (call.missed) clock else "$clock · ${formatDuration(call.durationMs)}"

    Row(
        modifier = Modifier.padding(start = 12.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(
                    when {
                        call.missed -> cs.error.copy(alpha = 0.12f)
                        isMe -> cs.onPrimaryContainer.copy(alpha = 0.12f)
                        else -> cs.primaryContainer
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            SymbolIcon(icon, color = iconColor, size = 20.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(
                text = label,
                color = textColor,
                fontSize = 14.sp,
                lineHeight = 16.8.sp,
                fontWeight = FontWeight.W500,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymbolIcon(
                    if (isMe) Symbols.call_made else Symbols.call_received,
                    color = if (call.missed) cs.error else dimColor,
                    size = 13.dp,
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = subtitle,
                    color = dimColor,
                    fontSize = 12.sp,
                    lineHeight = 14.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The original's `ViewsMark`: an eye and the compact count before the clock. */
@Composable
private fun PostViewsMark(views: Long, color: Color) {
    val label = stringResource(R.string.channel_post_views)
    Row(
        modifier = Modifier
            .padding(end = 4.dp, bottom = 2.dp)
            .clearAndSetSemantics { contentDescription = "$label: $views" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(Symbols.visibility, color = color, size = 12.dp)
        Spacer(Modifier.width(2.dp))
        Text(compactCount(views), color = color, fontSize = 10.sp, lineHeight = 12.sp)
    }
}

@Composable
private fun OutgoingStatusIcon(
    message: ChatMessage,
    otherReadTime: Long,
    dimColor: Color,
    onMedia: Boolean = false,
) {
    val read = otherReadTime > 0 && otherReadTime >= message.time
    if (message.failed) {
        SymbolIcon(Symbols.error, color = ErrorRed, size = 14.dp, fill = true, modifier = Modifier.padding(bottom = 1.dp))
    } else {
        DeliveryStatusIcon(
            sending = message.sending,
            double = read || message.status == "delivered",
            color = when {
                onMedia -> Color.White
                message.sending || !read -> dimColor
                else -> MaterialTheme.colorScheme.primary
            },
        )
    }
}

@Composable
private fun StoryReplyQuote(reply: StoryReply, myId: Long, isMe: Boolean, textColor: Color, onBounds: (Rect) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val accent = if (isMe) cs.onPrimaryContainer else cs.primary
    val label = stringResource(R.string.story_quote_label)
    val owner = reply.owner
    val ownerName = when {
        owner == null || !owner.isUser -> label
        owner.ownerId == myId -> stringResource(R.string.playback_pill_you)
        else -> observedContacts().get(owner.ownerId)?.name ?: label
    }
    var available by remember(reply) { mutableStateOf(reply.availableAt(System.currentTimeMillis())) }
    if (available && reply.expirationTime > 0) {
        LaunchedEffect(reply) {
            kotlinx.coroutines.delay((reply.expirationTime - System.currentTimeMillis()).coerceAtLeast(0L) + 1L)
            available = false
        }
    }
    Row(
        Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp)
            .onGloballyPositioned { onBounds(it.unclippedBounds()) }
            .clip(RoundedCornerShape(6.dp)).background(accent.copy(alpha = 0.10f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(3.dp, 48.dp).background(accent))
        Box(
            Modifier.padding(start = 4.dp).size(30.dp, 40.dp).clip(RoundedCornerShape(4.dp))
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            if (available) {
                AsyncImage(model = reply.previewUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                SymbolIcon(Symbols.history, color = accent, size = 18.dp)
            }
        }
        Column(Modifier.padding(horizontal = 8.dp)) {
            Text(ownerName, color = accent, fontSize = 12.5.sp, fontWeight = FontWeight.W600, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (available) label else stringResource(R.string.story_quote_gone), color = textColor.copy(alpha = 0.85f),
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Its tap is recognised by the row, which owns the only gesture handler here: a clickable
 * of its own would consume the press and the bubble would lose its long-press menu.
 */
@Composable
private fun ReplyQuote(
    reply: ReplyPreview,
    isMe: Boolean,
    myId: Long,
    textColor: Color,
    onBounds: (Rect) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val accent = if (isMe) cs.onPrimaryContainer else cs.primary
    val contacts = observedContacts()
    val fallback = stringResource(R.string.reply_quote_message)
    val name = when {
        reply.senderId == myId -> stringResource(R.string.playback_pill_you)
        reply.senderId != 0L -> contacts.get(reply.senderId)?.name ?: fallback
        else -> fallback
    }
    val unreadable = reply.encryption == MessageEncryption.WrongKey
    val replyBody = if (unreadable) {
        stringResource(R.string.chat_encryption_wrong_key)
    } else {
        reply.text.ifEmpty { reply.preview.label() }
    }
    Row(
        modifier = Modifier
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.10f))
            .onGloballyPositioned { onBounds(it.unclippedBounds()) },
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(accent),
        )
        Column(Modifier.padding(start = 5.dp, end = 8.dp, top = 3.dp, bottom = 3.dp)) {
            Text(
                text = name,
                color = accent,
                fontSize = 12.5.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.W600,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (replyBody.isNotEmpty()) {
                Text(
                    text = rememberInlineBody(
                        text = replyBody,
                        formats = if (unreadable) emptyList() else reply.formats,
                        accent = accent,
                        baseColor = textColor,
                    ),
                    color = if (unreadable) cs.error else textColor.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    lineHeight = 15.6.sp,
                    fontStyle = if (unreadable) FontStyle.Italic else FontStyle.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SenderAvatar(senderId: Long, onTap: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val contact = LocalChannelAuthor.current?.let { ContactRef(it.name, false, it.avatarUrl) } ?: observedContacts().get(senderId)
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .avatarFill(contact?.name.orEmpty())
            .clickableNoRipple(onTap),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = contact?.name?.firstOrNull()?.uppercase() ?: "?",
            color = AvatarFill.Letter,
            fontWeight = FontWeight.W600,
            fontSize = 12.sp,
            lineHeight = 10.8.sp,
        )
        if (!contact?.avatarUrl.isNullOrEmpty()) {
            AsyncImage(
                model = contact?.avatarUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
internal fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick,
    )

/**
 * A media tile's own tap, with the ripple a clickable draws — and its long press handed on
 * to the message menu at the touch point: a plain clickable takes a long press for a tap,
 * which opened the viewer where the menu belonged.
 */
@Composable
internal fun Modifier.tapWithBounds(onLongPress: (Offset) -> Unit, onTap: (Rect?) -> Unit): Modifier {
    val bounds = remember { LayoutRef<Rect?>(null) }
    val interactions = remember { MutableInteractionSource() }
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    return this
        .onGloballyPositioned { bounds.value = it.unclippedBounds() }
        .indication(interactions, ripple())
        .pointerInput(interactions) {
            detectTapGestures(
                onPress = { offset ->
                    val press = PressInteraction.Press(offset)
                    interactions.emit(press)
                    val released = tryAwaitRelease()
                    interactions.emit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                },
                onLongPress = { local -> currentOnLongPress((bounds.value?.topLeft ?: Offset.Zero) + local) },
                onTap = { currentOnTap(bounds.value) },
            )
        }
}

@Composable
private fun controlText(control: ControlMessage): String {
    val contacts = observedContacts()
    val account = pw.komet.app.frontend.LocalAccountSession.current
    val ownName = account.profile.profile.collectAsState().value?.fullName
    fun nameOf(id: Long): String? = if (id == account.accountId && ownName != null) ownName else contacts.get(id)?.name
    val sender = nameOf(control.senderId)
        ?: stringResource(R.string.user_placeholder_name, control.senderId)
    return when (control.kind) {
        ControlKind.System, ControlKind.Other -> control.title.orEmpty()
        ControlKind.Created -> stringResource(R.string.control_created, sender)
        ControlKind.Added -> {
            val unknown = stringResource(R.string.user_deleted_account)
            val names = control.userIds.joinToString(", ") { nameOf(it) ?: unknown }
            stringResource(R.string.control_added, sender, names)
        }
        ControlKind.Removed -> {
            val unknown = stringResource(R.string.user_deleted_account)
            val names = control.userIds.joinToString(", ") { nameOf(it) ?: unknown }
            stringResource(R.string.control_removed, sender, names)
        }
        ControlKind.Renamed -> control.title
            ?.let { stringResource(R.string.control_renamed_to, sender, it) }
            ?: stringResource(R.string.control_renamed, sender)
        ControlKind.PhotoChanged -> stringResource(R.string.control_photo_changed, sender)
        ControlKind.Left -> stringResource(R.string.control_left, sender)
        ControlKind.JoinedByLink -> stringResource(R.string.control_joined, sender)
        ControlKind.Pinned -> stringResource(R.string.control_pinned, sender)
    }
}

fun formatClock(ms: Long): String {
    if (ms <= 0L) return ""
    val cal = Calendar.getInstance()
    cal.timeInMillis = ms
    return "%02d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
}

/** The inline preview is a few dozen pixels; Telegram blurs it rather than show the blocks. */
private val PREVIEW_BLUR = 12.dp

/**
 * A message of nothing but one to four animoji, which the original draws large and without a
 * bubble; anything with an attachment, a forward or a reply stays an ordinary bubble.
 */
private fun jumboAnimojiOf(message: ChatMessage): List<String>? {
    if (message.isControl || message.forwarded != null || message.reply != null || message.storyReply != null) return null
    if (message.media.isNotEmpty() || message.file != null || message.voice != null || message.sticker != null) return null
    if (message.poll != null || message.contact != null || message.location != null || message.call != null) return null
    if (message.linkPreview != null || message.encryption == MessageEncryption.WrongKey) return null
    return MessageFormatting.animojiOnly(message.text, message.formats)
}


internal class ChannelAuthor(val chatId: Long, val name: String, val avatarUrl: String?)

internal val LocalChannelAuthor = staticCompositionLocalOf<ChannelAuthor?> { null }

internal val LocalSelfAuthor = staticCompositionLocalOf<ChannelAuthor?> { null }
