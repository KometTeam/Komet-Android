package pw.komet.app.frontend.chats.chat

import androidx.compose.ui.graphics.TileMode

import androidx.compose.ui.graphics.BlurEffect

import androidx.compose.animation.core.Animatable

import android.os.Build

import pw.komet.app.frontend.calls.call.rememberCallsReachable
import pw.komet.app.frontend.calls.call.CallBar
import pw.komet.app.frontend.calls.call.rememberChatCall
import pw.komet.app.frontend.calls.call.rememberStartCall
import pw.komet.app.backend.sdk.SdkRuntime
import pw.komet.app.data.chats.ButtonPress
import pw.komet.app.backend.protocol.textValue
import pw.komet.app.backend.protocol.longValue
import kotlinx.coroutines.flow.filterIsInstance
import pw.komet.app.frontend.widgets.TraceScroll
import pw.komet.app.frontend.stories.openStories
import pw.komet.app.frontend.stories.openStory
import pw.komet.app.frontend.stories.rememberStoryRing
import pw.komet.app.frontend.stories.storyRing
import pw.komet.app.frontend.widgets.LocalScreenHidden
import pw.komet.app.core.push.AppVisibility
import pw.komet.app.ui.format.MessageLinks
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.launchIfPossible
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.gestures.detectTapGestures
import pw.komet.app.frontend.widgets.SavedMessagesAvatar
import pw.komet.app.ui.theme.AvatarFill
import pw.komet.app.frontend.widgets.avatarFill
import androidx.compose.foundation.layout.BoxScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.rememberUpdatedState
import pw.komet.app.frontend.chats.chat.stickers.StickerSetsScreen
import pw.komet.app.frontend.chats.chat.stickers.StickerSettingsScreen
import pw.komet.app.frontend.chats.chat.stickers.StickerPackSheet
import pw.komet.app.frontend.widgets.ComposerMorphIcon
import pw.komet.app.frontend.widgets.ComposerAction
import pw.komet.app.frontend.chats.chat.stickers.StickerPeekState
import pw.komet.app.frontend.chats.chat.stickers.StickerPeekOverlay
import pw.komet.app.frontend.chats.chat.stickers.StickerPanelState
import pw.komet.app.frontend.chats.chat.stickers.StickerPanelSlot
import pw.komet.app.frontend.chats.chat.stickers.StickerPanel
import pw.komet.app.frontend.chats.chat.stickers.PeekAction
import kotlinx.coroutines.flow.debounce
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.platform.LocalConfiguration
import pw.komet.app.frontend.chats.chat.stickers.composerToggle
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import pw.komet.app.data.chats.ChatActivityKind
import pw.komet.app.frontend.widgets.TypingDots
import pw.komet.app.ui.format.TextFormat
import pw.komet.app.ui.format.ComposerFormats
import pw.komet.app.ui.format.FormatRange
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import pw.komet.app.ui.format.formatDateTimeWords
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import pw.komet.app.frontend.widgets.unclippedBounds
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import pw.komet.app.backend.SessionState
import pw.komet.app.R
import pw.komet.app.frontend.webapp.WebAppEntryPoint
import pw.komet.app.frontend.webapp.openMiniApp
import androidx.compose.ui.graphics.RectangleShape
import pw.komet.app.frontend.chats.chat.note.NotePlaybackPill
import pw.komet.app.frontend.chats.chat.note.openNote
import pw.komet.app.data.complaints.ComplaintTarget
import pw.komet.app.frontend.chats.ForwardMultiPickerScreen
import pw.komet.app.frontend.chats.BotGreetingCard
import pw.komet.app.frontend.chats.ChannelLiveBadge
import pw.komet.app.frontend.chats.rememberBotInfo
import pw.komet.app.frontend.chats.rememberToggleMute
import kotlinx.coroutines.Dispatchers
import pw.komet.app.data.links.LinkJoin
import pw.komet.app.data.links.MaxLink
import pw.komet.app.frontend.links.rememberMaxLinkOpener
import pw.komet.app.backend.text
import pw.komet.app.core.push.LaunchRequests
import pw.komet.app.backend.Api
import pw.komet.app.data.chats.MessagePreview
import pw.komet.app.data.chats.PinnedMessage
import pw.komet.app.frontend.downloads.rememberFileOpener
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.frontend.chats.chat.viewer.AccountMediaViewerSource
import pw.komet.app.frontend.chats.chat.viewer.MediaViewerActions
import pw.komet.app.frontend.chats.chat.viewer.MediaViewerOverlay
import pw.komet.app.frontend.chats.chat.viewer.ViewerBackdrop
import pw.komet.app.frontend.chats.chat.viewer.MediaViewerRequest
import pw.komet.app.frontend.chats.chat.viewer.ViewerMedia
import pw.komet.app.frontend.chats.chat.attach.AttachmentSheet
import pw.komet.app.frontend.chats.chat.attach.AttachmentActions
import pw.komet.app.frontend.chats.chat.attach.PollCreateSheet
import pw.komet.app.frontend.chats.chat.attach.rememberLocationFix
import pw.komet.app.frontend.chats.chat.attach.rememberLocationShare
import pw.komet.app.frontend.chats.chat.note.VideoNoteController
import pw.komet.app.frontend.chats.chat.note.VideoNoteFailure
import pw.komet.app.frontend.chats.chat.note.VideoNotePlayback
import pw.komet.app.frontend.chats.chat.autoplay.rememberInlineAutoplay
import pw.komet.app.frontend.chats.chat.wallpaper.ChatWallpaperLayer
import pw.komet.app.data.wallpaper.ChatWallpapers
import pw.komet.app.frontend.chats.chat.autoplay.LocalInlineAutoplay
import pw.komet.app.frontend.chats.chat.note.VideoNoteRecordingLayer
import pw.komet.app.frontend.chats.chat.note.noteBackdrop
import pw.komet.app.frontend.chats.chat.note.rememberNoteReveal
import pw.komet.app.frontend.chats.chat.note.rememberVideoNoteController
import pw.komet.app.frontend.chats.chat.voice.VoiceFailure
import pw.komet.app.frontend.chats.chat.voice.RecordingIndicator
import pw.komet.app.frontend.chats.chat.voice.VoicePlayback
import pw.komet.app.frontend.chats.chat.voice.VoiceRecordController
import pw.komet.app.frontend.chats.chat.voice.VoiceRecordFailure
import pw.komet.app.frontend.chats.chat.voice.rememberVoiceRecordController
import pw.komet.app.data.links.ResolvedLink
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.observedContacts
import pw.komet.app.frontend.chats.chatActivityLabel
import pw.komet.app.frontend.chats.info.ChatInfoScreen
import pw.komet.app.frontend.chats.info.ProfileTransitionOrigin
import pw.komet.app.frontend.chats.label
import pw.komet.app.frontend.widgets.EncryptionLockBadge
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.KometPill
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.openExternalUrl
import pw.komet.app.ui.format.TextTarget
import pw.komet.app.ui.format.formatDaySeparator
import pw.komet.app.ui.format.formatLastSeen as formatLastSeenMillis

private val OnlineGreen = Color(0xFF2EC36B)

/** How far down the viewport a jump parks its target, as in the original. */
private const val TARGET_ALIGNMENT = 0.4f

/** Leaves the unread separator just under the header when the chat opens on it. */
private val UNREAD_TOP_INSET = 44.dp

private const val UNREAD_SEARCH_PAGES = 15

internal class MessageActionsRequest(
    val item: MessageItem,
    val bounds: BubbleBounds,
    val tapPoint: Offset,
    val maxBubbleWidth: Dp,
    val noteMaxWidth: Dp,
)

/** A message to open the chat at: a linked post. [time] is the server's, or derived from the id. */
data class MessageTarget(val id: String, val time: Long) {
    companion object {
        /** A message id carries its time in milliseconds above its low 16 bits, as the original's `messageIdToTime` reads it. */
        fun of(messageId: Long) = MessageTarget(messageId.toString(), messageId shr 16)
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ChatScreen(
    chatId: Long,
    onBack: () -> Unit,
    share: LaunchRequests.Share? = null,
    joinLink: String? = null,
    openAt: MessageTarget? = null,
    botStart: String? = null,
    preview: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val startCall = rememberStartCall()
    val startVideo = rememberStartCall(video = true)
    val connectionError = stringResource(R.string.error_generic)
    val scope = rememberCoroutineScope()
    val notPorted = stringResource(R.string.feature_not_ported)
    val attachEncrypted = stringResource(R.string.attach_not_in_encrypted_chat)
    val messageNotLoaded = stringResource(R.string.chat_message_not_loaded)
    val linkOpenFailed = stringResource(R.string.shared_link_open_failed)
    val botStartFailed = stringResource(R.string.chat_screen_bot_start_failed)
    val reactionUnavailable = stringResource(R.string.reaction_unavailable)
    val subscribed = stringResource(R.string.chat_info_subscribed)
    val links = rememberMaxLinkOpener()
    val nothingToForward = stringResource(R.string.forward_nothing_to_forward)
    val channelUnavailable = stringResource(R.string.chat_forwarded_channel_unavailable)
    val buttonUnsupported = stringResource(R.string.inline_button_unsupported)
    /** A bot's line after a press arrives apart (NOTIF 143, `{chatId, text}`; the SDK's `bot.callback_answer`). */
    LaunchedEffect(chatId) {
        pw.komet.app.backend.Api.pushes
            .filterIsInstance<pw.komet.app.backend.protocol.ServerPush.Unsupported>()
            .collect { push ->
                if (push.rawOpcode != pw.komet.app.backend.Opcode.NOTIF_CALLBACK_ANSWER.wireValue) return@collect
                if (push.payload["chatId"].longValue() != chatId) return@collect
                push.payload["text"].textValue()?.takeIf { it.isNotBlank() }?.let(showNotification)
            }
    }
    val miniAppFailed = stringResource(R.string.mini_app_failed)
    val miniAppFallback = stringResource(R.string.max_link_nav_app_fallback)
    var schedulePicker by remember { mutableStateOf(false) }
    var scheduledAt by remember { mutableLongStateOf(0L) }
    val scheduleTitle = stringResource(R.string.schedule_title)
    val scheduleFailed = stringResource(R.string.schedule_failed)
    val scheduleDone = stringResource(R.string.schedule_done, formatDateTimeWords(scheduledAt))
    val pinnedNotice = stringResource(R.string.pinned_message_pinned)
    val unpinnedNotice = stringResource(R.string.pinned_message_unpinned)
    val pinFailed = stringResource(R.string.pinned_message_failed)
    val context = LocalContext.current
    val unknownUser = stringResource(R.string.user_placeholder_name, 0)

    val navigator = LocalScreenNavigator.current
    val controller = viewModel(key = "chat-$chatId") { ChatController(account, chatId) }
    val viewerBackdrop = remember { ViewerBackdrop() }
    LaunchedEffect(openAt) {
        val target = openAt ?: return@LaunchedEffect
        snapshotFlow { controller.loading }.first { !it }
        if (!controller.jump(target.id, target.time, null)) showNotification(messageNotLoaded)
    }
    var botStartPending by remember(chatId) { mutableStateOf(botStart != null) }
    var botStartPressed by remember(chatId) { mutableStateOf(false) }
    suspend fun startBot(payload: String?) {
        try {
            botStartPressed = account.messageActions.startBot(chatId, payload) == null
            if (!botStartPressed) showNotification(botStartFailed)
        } finally {
            botStartPending = false
        }
    }
    LaunchedEffect(chatId, botStart) {
        val payload = botStart ?: return@LaunchedEffect
        snapshotFlow { controller.loading }.first { !it }
        startBot(payload)
    }
    var attachSheet by remember { mutableStateOf(false) }
    var pollSheet by remember { mutableStateOf(false) }
    val noEncryptLocation = stringResource(R.string.chat_screen_no_encrypt_location)
    val noEncryptPolls = stringResource(R.string.chat_screen_no_encrypt_polls)
    val noEncryptContacts = stringResource(R.string.chat_screen_no_encrypt_contacts)
    val shareLocation = rememberLocationShare { latitude, longitude ->
        if (!controller.sendLocation(latitude, longitude)) showNotification(noEncryptLocation)
    }

    /**
     * Copying is what takes the time, and leaving the chat cancels it — so the files are held
     * until the queue owns them, and released otherwise. Without this a picked video would
     * leave its copy in the cache forever.
     */
    fun <T> sendStaged(
        sources: List<T>,
        caption: String,
        stage: suspend (T) -> PendingAttachment?,
    ) {
        scope.launch {
            val staged = mutableListOf<PendingAttachment>()
            try {
                sources.forEach { source -> stage(source)?.let(staged::add) }
                if (!controller.sendAttachments(context, staged.toList(), caption)) {
                    showNotification(attachEncrypted)
                }
                staged.clear()
            } finally {
                PickedMediaStore.release(staged)
            }
        }
    }

    val documentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { document ->
        if (document != null) {
            sendStaged(listOf(document), "") { PickedMediaStore.stageDocument(context, it) }
        }
    }
    val pickDocument = {
        if (!documentLauncher.launchIfPossible(arrayOf("*/*"))) showNotification(context.getString(R.string.no_app_for_action))
    }
    val stickerPanel = remember { StickerPanelState(scope, context) }
    val stickerPeek = remember { StickerPeekState() }
    var packSheetFor by remember { mutableStateOf<Long?>(null) }
    val packUnavailable = stringResource(R.string.sticker_pack_sheet_unavailable)
    val composerFocus = remember { FocusRequester() }
    val sendLabel = stringResource(R.string.chat_send_confirm_action)
    val pinLabel = stringResource(R.string.msg_actions_pin)
    val unpinLabel = stringResource(R.string.msg_actions_unpin)
    val stickerPinned = stringResource(R.string.sticker_pinned)
    val stickerUnpinned = stringResource(R.string.sticker_unpinned)
    val stickerActionFailed = stringResource(R.string.sticker_pack_sheet_action_failed)
    val imeInsets = WindowInsets.ime
    val screenDensity = LocalDensity.current
    val statusBarPx = WindowInsets.statusBars.getTop(screenDensity)
    val screenHeightPx = with(screenDensity) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    stickerPanel.maxHeightPx = screenHeightPx - statusBarPx - with(screenDensity) { 160.dp.toPx() }
    LaunchedEffect(stickerPanel) {
        val keyboard = snapshotFlow { imeInsets.getBottom(screenDensity).toFloat() }
        launch { keyboard.collect(stickerPanel::keyboardChanged) }
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        keyboard.debounce(KEYBOARD_SETTLE_MILLIS).collect(stickerPanel::keyboardSettled)
    }
    BackHandler(enabled = stickerPanel.shown && !stickerPeek.menuOpen) { stickerPanel.hide() }
    BackHandler(enabled = controller.selecting) { controller.clearSelection() }
    BackHandler(enabled = controller.search.active) { controller.search.close() }
    DisposableEffect(controller) {
        controller.preview = preview
        val previousOpen = account.chats.openChatId
        if (!preview) {
            account.chats.openChatId = chatId
            account.notifier.cancel(chatId)
        }
        controller.start()
        controller.catchUpReading()
        onDispose { if (!preview) account.chats.openChatId = previousOpen }
    }
    val appVisible by AppVisibility.visible.collectAsStateWithLifecycle()
    val screenHidden by LocalScreenHidden.current
    LaunchedEffect(appVisible, screenHidden) {
        if (appVisible && !screenHidden) controller.catchUpReading()
    }

    LaunchedEffect(share) {
        val shared = share?.takeIf { it.take() } ?: return@LaunchedEffect
        if (shared.items.isEmpty()) {
            controller.offerText(shared.text.orEmpty())
            return@LaunchedEffect
        }
        sendStaged(shared.items, shared.text.orEmpty()) { item ->
            val mime = context.contentResolver.getType(item.uri) ?: item.mime.orEmpty()
            when {
                mime.startsWith("image/") -> PickedMediaStore.stage(context, item.uri, video = false)
                mime.startsWith("video/") -> PickedMediaStore.stage(context, item.uri, video = true)
                else -> PickedMediaStore.stageDocument(context, item.uri)
            }
        }
    }
    controller.editFailure?.let { failure ->
        val reason = failure.text(context)
        LaunchedEffect(failure) {
            showNotification(reason)
            controller.editFailureReported()
        }
    }
    controller.encryptionFailure?.let { failure ->
        val reason = stringResource(
            when (failure) {
                EncryptionFailure.NoKey -> R.string.chat_encryption_no_key
                EncryptionFailure.TooLong -> R.string.chat_encryption_too_long
                EncryptionFailure.AwaitingPeer -> R.string.e2ee_awaiting_peer
                EncryptionFailure.Failed -> R.string.chat_encryption_failed
                EncryptionFailure.PhotoNoKey -> R.string.chat_media_send_no_encryption_key
                EncryptionFailure.PhotoFailed -> R.string.chat_media_send_photo_encrypt_failed
                EncryptionFailure.VideoRefused -> R.string.chat_media_send_video_not_encryptable
                EncryptionFailure.FileRefused -> R.string.chat_screen_no_encrypt_files
            },
        )
        LaunchedEffect(failure) {
            showNotification(reason)
            controller.encryptionFailureReported()
        }
    }

    val meta = controller.meta
    val listed by account.chats.chats.collectAsStateWithLifecycle()
    val archivedChats by account.chats.archivedChats.collectAsStateWithLifecycle()
    val member by remember(account, chatId) {
        derivedStateOf { listed.any { it.id == chatId } || archivedChats.any { it.id == chatId } }
    }
    val groupCall = rememberChatCall(meta?.takeIf { member && !preview })
    val chatType = meta?.type ?: "DIALOG"
    val peerId = chatId xor account.accountId
    val checkBot = !preview && meta?.type == "DIALOG" && chatId != 0L
    val peerIsBot by produceState(checkBot && account.contacts.knownBot(peerId) == true, account, peerId, checkBot) {
        if (checkBot && account.contacts.knownBot(peerId) == null) Api.authorized.first { it }
        value = checkBot && account.contacts.isBot(peerId)
    }
    val callableDialog = !preview && meta?.type == "DIALOG" && !meta.isSavedMessages &&
        peerId != 0L && peerId != account.accountId && !peerIsBot
    val botStartDue = checkBot && (meta?.bot?.suspended == true ||
        peerIsBot && !controller.loading && !botStartPressed && controller.messages.isEmpty())
    val greeting = rememberBotInfo(peerId.takeIf {
        botStartDue && controller.messages.isEmpty() && !controller.search.active && joinLink == null
    })?.startMessage
    val animoji = account.animoji
    val reactionSet by animoji.reactions.collectAsStateWithLifecycle()
    LaunchedEffect(animoji) { animoji.ensureReactionsLoaded() }
    val sessionState by Api.state.collectAsState()

    var viewer by remember { mutableStateOf<MediaViewerRequest?>(null) }
    var profileOpen by remember { mutableStateOf(false) }
    var composerFieldBounds by remember { mutableStateOf(Rect.Zero) }
    var composerHeightPx by remember { mutableIntStateOf(0) }
    var flightFrom by remember { mutableStateOf<Rect?>(null) }
    var flight by remember { mutableStateOf<SendFlight?>(null) }
    var screenBounds by remember { mutableStateOf(Rect.Zero) }
    var bubbleWidthLimit by remember { mutableStateOf(0.dp) }
    LaunchedEffect(controller.sentFlightId) {
        val id = controller.sentFlightId ?: return@LaunchedEffect
        val from = flightFrom ?: return@LaunchedEffect controller.flightLanded()
        flightFrom = null
        val next = SendFlight(id, from)
        flight = next
        val ready = withTimeoutOrNull(FLIGHT_WAIT_MILLIS) { snapshotFlow { next.measured }.first { it } }
        if (ready != null) next.fly()
        flight = null
        controller.flightLanded()
    }
    val viewerSource = remember(account) { AccountMediaViewerSource(account) }
    val viewerSourceName = controller.meta?.title ?: chatFallbackTitle(controller.meta?.isSavedMessages == true)
    var failedMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var actionsFor by remember { mutableStateOf<MessageActionsRequest?>(null) }
    var chatViewport by remember { mutableStateOf(Rect.Zero) }
    var confirmDelete by remember { mutableStateOf<List<ChatMessage>?>(null) }
    val clipboard = LocalClipboardManager.current
    val copied = stringResource(R.string.message_copied)
    fun onMediaTap(message: ChatMessage, index: Int, origin: Rect?) {
        if (message.sending) {
            controller.cancelSend(message)
            return
        }
        val tapped = message.media.getOrNull(index) ?: return
        if (tapped.kind == MediaKind.PHOTO && tapped.url.isNullOrEmpty() && tapped.previewBytes == null) return
        val pages = message.media.filterNot { it.isNote }
        viewer = MediaViewerRequest(
            chatId = chatId,
            messageId = message.id,
            senderId = message.senderId,
            time = message.time,
            caption = message.text.ifEmpty { null },
            media = pages,
            initialIndex = pages.indexOf(tapped).coerceAtLeast(0),
            origin = origin,
            sourceName = viewerSourceName,
        )
    }

    fun openProfile(peerId: Long, name: String?, avatarUrl: String?) {
        if (peerId == 0L || peerId == controller.myId) return
        account.chats.rememberDialog(peerId, name ?: unknownUser, avatarUrl)
        val dialogId = peerId xor controller.myId
        if (dialogId == chatId) return
        val target = navigator ?: return
        target.pushProfile("ChatInfo") { ChatInfoScreen(chatId = dialogId, onBack = { target.pop() }) }
    }

    fun onSenderTap(senderId: Long) {
        val contact = account.contacts.get(senderId)
        openProfile(senderId, contact?.name, contact?.avatarUrl)
    }

    fun mentionNotFound(nickname: String) =
        context.getString(R.string.chat_mention_not_found, nickname)

    fun openMention(nickname: String) {
        scope.launch {
            when (val resolved = account.links.resolve(account.links.nicknameUrl(nickname))) {
                is ResolvedLink.User -> openProfile(
                    resolved.contactId,
                    resolved.name,
                    resolved.avatarUrl,
                )
                is ResolvedLink.Chat -> {
                    val target = navigator
                    if (target == null || account.chats.meta(resolved.chatId) == null) {
                        showNotification(mentionNotFound(nickname))
                    } else {
                        target.push("Chat") {
                            ChatScreen(chatId = resolved.chatId, onBack = { target.pop() })
                        }
                    }
                }
                is ResolvedLink.Failed, null -> showNotification(mentionNotFound(nickname))
            }
        }
    }

    fun scheduleAt(millis: Long) {
        schedulePicker = false
        scheduledAt = millis
        controller.schedule(millis) { done ->
            showNotification(if (done) scheduleDone else scheduleFailed)
        }
    }

    val voiceDownloadFailed = stringResource(R.string.voice_download_failed)
    val voicePlaybackFailed = stringResource(R.string.voice_playback_failed)
    val voicePlayback = remember {
        VoicePlayback(context, scope) { failure ->
            showNotification(
                when (failure) {
                    VoiceFailure.Download -> voiceDownloadFailed
                    VoiceFailure.Playback -> voicePlaybackFailed
                },
            )
        }
    }
    DisposableEffect(voicePlayback) { onDispose { voicePlayback.release() } }
    val notePlayback = remember { VideoNotePlayback.shared(context) }
    val inlineAutoplay = rememberInlineAutoplay(chatId, notePlayback, suspended = viewer != null)
    val postViews = if (controller.meta?.type == "CHANNEL" && !preview) {
        remember(account, chatId) {
            PostViews(scope, chatId, SdkPostViews(SdkRuntime.calls), SdkPostReactions(SdkRuntime.calls)) { id, info ->
                account.messageActions.storeReactions(chatId, id.toString(), info)
            }
        }
    } else {
        null
    }
    val commentCounts = if (meta?.commentsEnabled == true && !preview) {
        remember(account, chatId) { CommentCounts(scope) { account.comments.counts(chatId, it) } }
    } else null

    val chatView = LocalView.current
    val noMicAccess = stringResource(R.string.voice_no_mic_access)
    val recordFailed = stringResource(R.string.voice_record_failed)
    val encodeFailed = stringResource(R.string.voice_encode_failed)
    val voiceRecord = rememberVoiceRecordController(
        onRecorded = { recording, durationMs, levels ->
            controller.sendVoice(recording, durationMs, levels)
            Haptics.send(chatView)
        },
        onFailure = { failure ->
            showNotification(
                when (failure) {
                    VoiceRecordFailure.NoMicrophone -> noMicAccess
                    VoiceRecordFailure.StartFailed -> recordFailed
                    VoiceRecordFailure.EncodeFailed -> encodeFailed
                },
            )
        },
    )
    val noteFailures = mapOf(
        VideoNoteFailure.NoAccess to stringResource(R.string.note_no_camera_and_mic),
        VideoNoteFailure.NoCamera to stringResource(R.string.note_no_camera),
        VideoNoteFailure.NoMicrophone to noMicAccess,
        VideoNoteFailure.CameraUnavailable to stringResource(R.string.note_camera_unavailable),
        VideoNoteFailure.StartFailed to stringResource(R.string.note_record_failed),
        VideoNoteFailure.SaveFailed to stringResource(R.string.note_save_failed),
    )
    val videoNote = rememberVideoNoteController(
        onRecorded = { note ->
            controller.sendVideoNote(note)
            Haptics.send(chatView)
        },
        onFailure = { failure -> noteFailures[failure]?.let(showNotification) },
    )
    val noteReveal = rememberNoteReveal(videoNote.isRecording)

    val openFile = rememberFileOpener()

    /** A link whose words name another site asks first, as Telegram's does. */
    var disguisedLink by remember { mutableStateOf<TextTarget.Url?>(null) }
    fun openLink(url: String) {
        if (!links.open(url) && !openExternalUrl(context, url)) showNotification(linkOpenFailed)
    }

    /** A bot's REQUEST_GEO_LOCATION button: the place is shown in a sheet and sent as an ordinary message on Send. */
    var botLocationOpen by remember { mutableStateOf(false) }
    var botLocation by remember { mutableStateOf<android.location.Location?>(null) }
    val locateForBot = rememberLocationFix(
        onStart = {
            botLocation = null
            botLocationOpen = true
        },
    ) { location -> if (location == null) botLocationOpen = false else botLocation = location }
    if (botLocationOpen) {
        BotLocationSheet(
            location = botLocation,
            onSend = { location ->
                botLocationOpen = false
                if (!controller.sendLocation(location.latitude, location.longitude)) showNotification(noEncryptLocation)
            },
            onRefresh = locateForBot,
            onDismiss = { botLocationOpen = false },
        )
    }

    /**
     * A bot's REQUEST_CONTACT button, as MAX 26.43.0 does it: asked first, then an
     * ordinary press (118) of that button — the server hands the number to the bot.
     */
    var contactRequest by remember { mutableStateOf<(() -> Unit)?>(null) }
    contactRequest?.let { press ->
        ConfirmCard(
            title = stringResource(R.string.web_app_phone_title),
            message = stringResource(R.string.bot_contact_request_message),
            confirmLabel = stringResource(R.string.web_app_phone_share),
            cancelLabel = stringResource(R.string.web_app_phone_decline),
            destructive = false,
            onConfirm = {
                contactRequest = null
                press()
            },
            onDismiss = { contactRequest = null },
        )
    }

    disguisedLink?.let { link ->
        ConfirmCard(
            title = stringResource(R.string.link_disguised_title),
            message = stringResource(
                R.string.link_disguised_message,
                link.claimedHost.orEmpty(),
                MessageLinks.hostOf(link.url) ?: link.url,
            ),
            confirmLabel = stringResource(R.string.chat_preview_open),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = false,
            onConfirm = {
                disguisedLink = null
                openLink(link.url)
            },
            onDismiss = { disguisedLink = null },
        )
    }

    fun onFileDownload(message: ChatMessage, file: FileAttach) {
        openFile(file.downloadRequest(account.accountId, chatId, message, viewerSourceName))
    }

    fun press(message: ChatMessage, keyboard: InlineKeyboard, button: InlineButton) {
        val callbackId = keyboard.callbackId
        if (callbackId == null) {
            showNotification(buttonUnsupported)
            return
        }
        scope.launch {
            val outcome = account.messageActions.sendCallback(
                chatId = chatId,
                messageId = message.id,
                callbackId = callbackId,
                payload = button.payload,
                type = button.type,
                row = button.row,
                column = button.column,
            )
            when (outcome) {
                ButtonPress.Pressed -> Unit
                ButtonPress.Stale -> showNotification(context.getString(R.string.bot_button_stale))
                ButtonPress.Failed -> showNotification(context.getString(R.string.bot_button_failed))
                ButtonPress.Unconfirmed -> showNotification(context.getString(R.string.bot_button_unconfirmed))
            }
        }
    }

        fun onInlineButton(message: ChatMessage, keyboard: InlineKeyboard, button: InlineButton) {
        when (button.kind) {
            InlineButtonKind.Link -> {
                openLink(button.url ?: return)
            }
            InlineButtonKind.Clipboard -> {
                val payload = button.payload ?: return
                clipboard.setText(AnnotatedString(payload))
                showNotification(context.getString(R.string.msg_actions_copied))
            }
            InlineButtonKind.OpenApp -> {
                val deeplink = button.webApp?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
                val startParam = button.payload
                    ?: deeplink?.getQueryParameter("startapp")
                    ?: deeplink?.getQueryParameter("startApp")
                val fromChat = deeplink?.getQueryParameter("chat_id")?.toLongOrNull() ?: chatId
                val botId = button.contactId ?: message.senderId.takeIf { it > 0L }
                if (botId == null || navigator == null) {
                    showNotification(miniAppFailed)
                } else {
                    navigator.openMiniApp(botId, button.text, WebAppEntryPoint.INLINE_BUTTON, fromChat, startParam)
                }
            }
            InlineButtonKind.Message -> if (!controller.sendButtonText(button.text)) showNotification(buttonUnsupported)
            InlineButtonKind.RequestContact -> contactRequest = { press(message, keyboard, button) }
            InlineButtonKind.RequestLocation -> if (controller.encrypted) showNotification(noEncryptLocation) else locateForBot()
            InlineButtonKind.Callback -> press(message, keyboard, button)
        }
    }

    fun onTextTarget(target: TextTarget) {
        when (target) {
            is TextTarget.Url -> if (target.claimedHost != null) disguisedLink = target else openLink(target.url)
            is TextTarget.Mention -> onSenderTap(target.userId)
            is TextTarget.Nickname -> openMention(target.name)
        }
    }

    fun openComments(post: ChatMessage) {
        val target = navigator ?: return
        val counts = commentCounts ?: return
        val postId = post.id.toLongOrNull() ?: return
        target.push("Comments") {
            DisposableEffect(counts, postId) {
                onDispose { counts.want(postId, refresh = true) }
            }
            CommentsScreen(
                chatId, viewerSourceName, controller.meta?.avatarUrl, post,
                onSenderTap = ::onSenderTap,
                onTextTarget = ::onTextTarget,
                onFileDownload = ::onFileDownload,
                voicePlayback = voicePlayback,
                notePlayback = notePlayback,
                reactionAllowed = controller::reactionAllowed,
                onBack = { target.pop() },
            )
        }
    }

    fun openScheduled() {
        val target = navigator ?: return
        target.push("ScheduledMessages") {
            ScheduledMessagesScreen(
                chatId = chatId,
                chatName = controller.meta?.title
                    ?: chatFallbackTitle(controller.meta?.isSavedMessages == true),
                onBack = { target.pop() },
            )
        }
    }

    fun openInfo(origin: ProfileTransitionOrigin?) {
        val target = navigator ?: return
        profileOpen = origin != null
        target.pushProfile("ChatInfo") {
            DisposableEffect(Unit) { onDispose { profileOpen = false } }
            ChatInfoScreen(
                chatId = chatId,
                onBack = { target.pop() },
                openedFromChat = true,
                transitionOrigin = origin,
            )
        }
    }

    fun startForward(messages: List<ChatMessage>) {
        val request = forwardRequestOf(chatId, messages, "") ?: run {
            showNotification(nothingToForward)
            return
        }
        controller.clearSelection()
        val target = navigator ?: return
        target.push("ForwardMultiPicker") {
            ForwardMultiPickerScreen(
                request = request,
                onBack = { target.pop() },
                onSentToOne = { picked ->
                    if (picked == chatId) target.pop() else target.replaceTop("Chat") { ChatScreen(chatId = picked, onBack = { target.pop() }) }
                },
            )
        }
    }

    val privacy by account.privacy.settings.collectAsStateWithLifecycle()
    val doubleTapReaction = privacy.doubleTapReaction

    fun react(message: ChatMessage, emoji: String) {
        if (!controller.toggleReaction(message, emoji)) {
            scope.launch { Haptics.error(chatView) }
            showNotification(reactionUnavailable)
        }
    }

    val mentionJumps = remember(chatId) { MentionJumps(scope, chatId, SdkMentions(SdkRuntime.calls)) }
    LaunchedEffect(mentionJumps, controller.meta?.lastMentionId) {
        if (!preview) mentionJumps.prime(controller.meta?.lastMentionId ?: 0L, controller.ownReadMark)
    }

    fun jump(messageId: String, time: Long, from: String?) {
        scope.launch {
            if (!controller.jump(messageId, time, from)) showNotification(messageNotLoaded)
        }
    }

    LaunchedEffect(controller.search.moves) {
        controller.search.current?.let { hit -> jump(hit.messageId, hit.time, null) }
    }

    fun reportPin(result: PinResult) {
        showNotification(
            when (result) {
                PinResult.Pinned -> pinnedNotice
                PinResult.Unpinned -> unpinnedNotice
                PinResult.Failed -> pinFailed
            },
        )
    }

    fun onStoryReplyTap(message: ChatMessage, reply: StoryReply) {
        if (controller.selecting) {
            controller.toggleSelection(message)
            return
        }
        val target = navigator ?: return
        val origin = target.stack.lastOrNull()
        scope.launch {
            val owner = reply.owner
            val story = if (owner != null && reply.availableAt(System.currentTimeMillis())) {
                account.stories.storyById(owner, reply.storyId)
            } else null
            if (target.stack.lastOrNull() !== origin) return@launch
            val now = System.currentTimeMillis()
            if (story != null && story.owner == owner && !story.expiredAt(now) && reply.availableAt(now)) {
                target.openStory(account.accountId, story)
            } else {
                showNotification(context.getString(R.string.story_unavailable))
            }
        }
    }

    fun onForwardedTap(message: ChatMessage, source: ForwardedFrom) {
        if (controller.selecting) {
            controller.toggleSelection(message)
            return
        }
        if (!source.isChannel) {
            onSenderTap(source.senderId)
            return
        }
        val sourceChatId = source.chatId
        if (sourceChatId == null || (sourceChatId != chatId && account.chats.meta(sourceChatId) == null)) {
            showNotification(channelUnavailable)
            return
        }
        if (sourceChatId == chatId) {
            source.messageId?.let { jump(it, source.time, message.id) }
            return
        }
        val target = navigator ?: return
        target.push("Chat") { ChatScreen(chatId = sourceChatId, onBack = { target.pop() }) }
    }

    CompositionLocalProvider(LocalInlineAutoplay provides inlineAutoplay, LocalPostViews provides postViews) {
    Box(Modifier.fillMaxSize().onGloballyPositioned { screenBounds = it.unclippedBounds() }) {
    Column(
        Modifier
            .fillMaxSize()
            .chatBackdrop(viewerBackdrop, actionsFor != null)
            .background(cs.surface),
    ) {
        if (controller.search.active) {
            ChatSearchBar(controller.search, onClose = controller.search::close)
        } else if (controller.selecting) {
            SelectionBar(
                count = controller.selected.size,
                canCopy = controller.selectedMessages().any { it.text.isNotEmpty() },
                onClose = controller::clearSelection,
                onCopy = {
                    val text = controller.selectedMessages()
                        .filter { it.text.isNotEmpty() }
                        .joinToString("\n") { it.text }
                    clipboard.setText(AnnotatedString(text))
                    showNotification(copied)
                    controller.clearSelection()
                },
                onForward = { startForward(controller.selectedMessages()) },
                onDelete = { confirmDelete = controller.selectedMessages() },
            )
        } else {
            ChatHeaderBar(
                controller = controller,
                sessionState = sessionState,
                onBack = onBack,
                onCall = groupCall ?: startCall?.takeIf { callableDialog }?.let { start -> { start(peerId) } },
                onVideoCall = startVideo?.takeIf { callableDialog }?.let { start -> { start(peerId) } },
                onSearch = controller.search::open,
                onScheduled = ::openScheduled,
                onInfo = ::openInfo,
                heroHidden = profileOpen,
            )
        }

        if (!preview) CallBar(meta?.groupCall, groupCall)
        val pinned by controller.pinned.collectAsStateWithLifecycle()
        if (!controller.search.active && !controller.selecting) {
            pinned?.let { target ->
                PinnedMessageBar(
                    pinned = target,
                    canUnpin = controller.meta?.canPin == true,
                    onTap = { jump(target.id.toString(), target.time, null) },
                    onUnpin = { scope.launch { reportPin(controller.unpin()) } },
                    onHide = {
                        account.scope.launch(Dispatchers.Main) {
                            if (!account.chats.setPinVisible(chatId, target.id, false)) showNotification(pinFailed)
                        }
                    },
                )
            }
        }
        if (!preview && !controller.search.active && !controller.selecting) {
            if (meta?.type == "DIALOG" && !meta.isSavedMessages) NonContactBar(controller)
            NotePlaybackPill(
                shape = RectangleShape,
                onOpen = { track ->
                    if (track.chatId == chatId) jump(track.messageId, track.time, null) else navigator?.openNote(track)
                },
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { chatViewport = it.boundsInRoot() },
        ) {
            ChatWallpapers.effective(account.accountId, chatId)?.let { ChatWallpaperLayer(it) }
            val messages = controller.messages
            val listState = rememberLazyListState()
            TraceScroll("Chat", listState)
            val items = remember(messages, controller.unreadAnchorTime, controller.gaps) {
                val last = messages.lastOrNull()
                if (last != null && last.sending && last.senderId == controller.myId && listState.firstVisibleItemIndex <= 2) {
                    listState.requestScrollToItem(0)
                }
                buildItems(messages, controller.unreadAnchorTime, controller.gaps, controller::identityOf)
            }
            val currentItems by rememberUpdatedState(items)
            val floatingDate = remember(listState) { FloatingDateState(listState) { currentItems } }

            if (messages.isEmpty() && greeting == null) {
                if (controller.loading) {
                    ChatLoadingShimmer(Modifier.fillMaxSize())
                } else {
                    val card = controller.peerCard
                    if (card != null) {
                        PeerInfoCard(
                            name = controller.meta?.title.orEmpty(),
                            card = card,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.chat_no_messages),
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
            }

            LaunchedEffect(listState, items.size) {
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
                    .collect { last ->
                        if (last != null && last >= items.size - 6) controller.loadMore()
                    }
            }

            /**
             * Scrolling past a hole is what fills it, one page per scroll, so a reader who
             * stops is never charged for the rest of it.
             */
            LaunchedEffect(listState, items) {
                val holes = items.filterIsInstance<GapItem>()
                if (holes.isEmpty()) return@LaunchedEffect
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key } }
                    .collect { visible ->
                        holes.firstOrNull { it.key in visible }
                            ?.let { controller.fillGap(it.gap) }
                    }
            }

            /**
             * A chat with unread messages opens on the first of them. History is paged back
             * only while the separator sits at the very top of what is loaded, and never
             * more than [UNREAD_SEARCH_PAGES] times: a stale unread count must not turn
             * opening a chat into a download of its whole history.
             */
            var positioned by remember { mutableStateOf(controller.unreadCount <= 0) }
            var pagesForUnread by remember { mutableIntStateOf(0) }
            val unreadInset = with(LocalDensity.current) { UNREAD_TOP_INSET.toPx() }
            LaunchedEffect(items, positioned) {
                if (positioned || items.isEmpty()) return@LaunchedEffect
                val separator = items.indexOfFirst { it is UnreadItem }
                if (separator < 0 && !controller.freshLoaded) return@LaunchedEffect
                val olderLoaded = separator > 0 && items.take(separator).any { it is MessageItem }
                if (separator < 0 || (!olderLoaded && !controller.hasMoreHistory)) {
                    positioned = true
                    return@LaunchedEffect
                }
                if (!olderLoaded) {
                    if (pagesForUnread >= UNREAD_SEARCH_PAGES) {
                        positioned = true
                    } else {
                        pagesForUnread++
                        controller.loadMore()
                    }
                    return@LaunchedEffect
                }
                val viewport = listState.layoutInfo.viewportSize.height
                if (viewport <= 0) return@LaunchedEffect
                listState.scrollToItem(
                    index = items.size - 1 - separator,
                    scrollOffset = -(viewport - unreadInset).toInt(),
                )
                positioned = true
            }

            val pageDownThreshold = with(LocalDensity.current) { 100.dp.toPx() }
            val pageDown = remember { PageDownState(pageDownThreshold) }
            var lastSeenId by remember { mutableStateOf(messages.lastOrNull()?.id) }
            LaunchedEffect(messages.lastOrNull()?.id, positioned) {
                val last = messages.lastOrNull() ?: return@LaunchedEffect
                val ownSend = last.senderId == controller.myId && last.sending
                if (!positioned || (last.id == lastSeenId && controller.unreadCount > 0)) {
                    lastSeenId = last.id
                    return@LaunchedEffect
                }
                if (!ownSend && listState.firstVisibleItemIndex <= 2) {
                    listState.animateScrollToItem(0)
                } else if (lastSeenId != null && last.id != lastSeenId && last.senderId != controller.myId) {
                    pageDown.arrived()
                }
                lastSeenId = last.id
            }

            LaunchedEffect(controller.scrollTarget, items) {
                val target = controller.scrollTarget ?: return@LaunchedEffect
                val position = items.indexOfFirst { it is MessageItem && it.message.id == target }
                if (position < 0) return@LaunchedEffect
                val viewport = listState.layoutInfo.viewportSize.height
                listState.animateScrollToItem(
                    index = items.size - 1 - position,
                    scrollOffset = -(viewport * TARGET_ALIGNMENT).toInt(),
                )
                controller.scrollHandled()
            }

            val windowWidthPx = LocalWindowInfo.current.containerSize.width
            var listWidthPx by remember { mutableIntStateOf(windowWidthPx) }
            Box(Modifier.fillMaxSize().onSizeChanged { listWidthPx = it.width }.noteBackdrop(noteReveal)) {
                val maxWidth = with(LocalDensity.current) { listWidthPx.toDp() }
                val maxBubbleWidth = minOf(maxWidth * 0.75f, 560.dp)
                bubbleWidthLimit = maxBubbleWidth
                /** A round note grows to 1.7× while it plays, so it may take nearly the width. */
                val noteMaxWidth = minOf(maxWidth - 24.dp, 560.dp)
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(pageDown),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp + with(LocalDensity.current) { composerHeightPx.toDp() }),
                ) {
                    val peerCard = controller.peerCard?.takeIf { items.isNotEmpty() && !controller.hasMoreHistory && !controller.loadingMore }
                    items(
                        count = items.size + if (controller.loadingMore || peerCard != null) 1 else 0,
                        key = { index ->
                            when {
                                index < items.size -> items[items.size - 1 - index].key
                                peerCard != null -> "peer_card"
                                else -> "load_more"
                            }
                        },
                    ) { index ->
                        if (index >= items.size && peerCard != null) {
                            PeerInfoCard(name = controller.meta?.title.orEmpty(), card = peerCard)
                            return@items
                        }
                        if (index >= items.size) {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = cs.onSurfaceVariant,
                                    strokeWidth = 2.dp,
                                )
                            }
                            return@items
                        }
                        Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = tween(SendFlight.MILLIS, easing = ListItemEasing))) {
                        when (val item = items[items.size - 1 - index]) {
                            is DateItem -> DateSeparator(
                                item.dayStartMs,
                                Modifier.graphicsLayer { alpha = if (floatingDate.hides(item.key)) 0f else 1f },
                            )
                            is UnreadItem -> UnreadSeparator()
                            is GapItem -> HistoryGapSeparator()
                            is MessageItem -> SwipeToReply(
                                enabled = !controller.selecting && !item.message.isControl &&
                                    !item.message.sending && !item.message.failed,
                                outgoing = item.message.senderId == controller.myId,
                                onReply = { controller.startReply(item.message) },
                            ) { Box {
                                val rowFlight = flight?.takeIf { it.identity == item.identity }
                                MessageBubble(
                                message = item.message,
                                prev = item.prev,
                                next = item.next,
                                myId = controller.myId,
                                chatId = controller.chatId,
                                chatType = chatType,
                                otherReadTime = controller.otherReadTime,
                                maxBubbleWidth = maxBubbleWidth,
                                commentCounts = commentCounts,
                                onCommentsTap = ::openComments,
                                onMediaTap = ::onMediaTap,
                                onCancelUpload = { controller.cancelSend(it) },
                                uploadProgress = controller.uploadProgress(item.message),
                                onSenderTap = ::onSenderTap,
                                onFailedTap = { failedMessage = it },
                                onLongPress = { pressed, bounds, tapPoint ->
                                    if (controller.selecting) {
                                        controller.toggleSelection(pressed)
                                    } else {
                                        actionsFor = MessageActionsRequest(
                                            item = item,
                                            bounds = bounds,
                                            tapPoint = tapPoint,
                                            maxBubbleWidth = maxBubbleWidth,
                                            noteMaxWidth = noteMaxWidth,
                                        )
                                    }
                                },
                                onTap = { if (controller.selecting) controller.toggleSelection(it) },
                                onDoubleTap = doubleTapReaction?.let { emoji ->
                                    { tapped ->
                                        if (!controller.selecting && !tapped.sending && !tapped.failed &&
                                            controller.reactionAllowed(tapped, emoji)
                                        ) {
                                            Haptics.tap(chatView)
                                            controller.toggleReaction(tapped, emoji)
                                        }
                                    }
                                },
                                onReactionTap = { message, emoji -> react(message, emoji) },
                                onTextTarget = ::onTextTarget,
                                onInlineButton = ::onInlineButton,
                                onFileDownload = ::onFileDownload,
                                voicePlayback = voicePlayback,
                                notePlayback = notePlayback,
                                noteMaxWidth = noteMaxWidth,
                                onStickerTap = { sticker ->
                                    val id = sticker.stickerId?.toLongOrNull()
                                    if (id == null) showNotification(packUnavailable) else packSheetFor = id
                                },
                                onNoteTap = { tapped, note ->
                                    if (controller.selecting) {
                                        controller.toggleSelection(tapped)
                                    } else {
                                        notePlayback.toggle(chatId, tapped.id, note, tapped.senderId, tapped.time)
                                    }
                                },
                                onForwardedTap = ::onForwardedTap,
                                onStoryReplyTap = ::onStoryReplyTap,
                                onReplyTap = { from, reply ->
                                    if (controller.selecting) {
                                        controller.toggleSelection(from)
                                    } else {
                                        jump(reply.messageId, reply.time, from.id)
                                    }
                                },
                                selected = item.message.id in controller.selected,
                                highlighted = item.message.id == controller.highlighted,
                                identity = item.identity,
                                hidden = rowFlight != null ||
                                    actionsFor?.item?.identity == item.identity,
                                onBubbleBounds = if (rowFlight == null) null else { bounds ->
                                    rowFlight.bubble = bounds
                                    rowFlight.item = item
                                },
                                onRowBounds = if (rowFlight == null) null else { bounds -> rowFlight.row = bounds },
                            )
                                if (controller.selecting) SelectionTapCatcher { controller.toggleSelection(item.message) }
                            } }
                        }
                        }
                    }
                }
                FloatingDate(floatingDate, listState, Modifier.align(Alignment.TopCenter))
                if (greeting != null) {
                    BotGreetingCard(
                        greeting,
                        Modifier.padding(bottom = with(LocalDensity.current) { composerHeightPx.toDp() }),
                    )
                }
            }

            if (controller.search.active && controller.search.showingList) {
                ChatSearchResults(
                    search = controller.search,
                    myId = controller.myId,
                    meta = meta,
                    onOpen = controller.search::show,
                )
            }

            val atBottom by remember {
                derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < BOTTOM_SLACK_PX }
            }
            LaunchedEffect(atBottom) { if (atBottom) pageDown.reachedBottom() }
            val farFromBottom by remember { derivedStateOf { listState.firstVisibleItemIndex > 25 } }
            val pageDownVisible = !(controller.search.active && controller.search.showingList) &&
                (controller.hasReturnAnchor || (!atBottom && (pageDown.shownByScroll || farFromBottom)))
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 12.dp + with(LocalDensity.current) { composerHeightPx.toDp() }),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            val mentionLabel = stringResource(R.string.chat_mentions_next)
            PageDownButton(
                visible = mentionJumps.pending.isNotEmpty() && !controller.search.active,
                unseen = mentionJumps.pending.size,
                onTap = { mentionJumps.next()?.let { target -> jump(target.messageId.toString(), target.time, null) } },
                icon = Symbols.alternate_email,
                iconSize = 22.dp,
                modifier = Modifier.padding(bottom = 12.dp).semantics { contentDescription = mentionLabel },
            )
            PageDownButton(
                visible = pageDownVisible,
                unseen = pageDown.unseen,
                onTap = {
                    if (controller.popReturnAnchor() != null) return@PageDownButton
                    scope.launch {
                        if (listState.firstVisibleItemIndex > 60) {
                            listState.scrollToItem(0)
                        } else {
                            listState.animateScrollToItem(0)
                        }
                    }
                },
            )
            }

            VideoNoteRecordingLayer(videoNote, noteReveal)
        }
        val fadeColor = cs.surface
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { composerHeightPx = it.height }
                .drawBehind {
                    val above = ComposerFadeAbove.toPx()
                    val solid = ComposerFadeSolid.toPx()
                    drawRect(
                        Brush.verticalGradient(
                            listOf(fadeColor.copy(alpha = 0f), fadeColor),
                            startY = -above,
                            endY = solid,
                        ),
                        topLeft = Offset(0f, -above),
                        size = Size(size.width, above + solid),
                    )
                    drawRect(fadeColor, topLeft = Offset(0f, solid), size = Size(size.width, (size.height - solid).coerceAtLeast(0f)))
                },
        ) {

        if (!preview) {
        val joinable = joinLink != null && !member
        val readOnlyChannel = controller.meta?.type == "CHANNEL" && !account.chats.isAdmin(chatId)
        if (controller.search.active) {
            ChatSearchNavigator(controller.search) { dayStart ->
                scope.launch { if (!controller.jumpToDate(dayStart)) showNotification(messageNotLoaded) }
            }
        }
        if (!controller.search.active && joinable) {
            val channel = controller.meta?.type == "CHANNEL"
            var joining by remember { mutableStateOf(false) }
            PillBar(
                label = stringResource(if (channel) R.string.chat_info_action_subscribe else R.string.chat_info_action_join),
            ) {
                if (joining || joinLink == null) return@PillBar
                joining = true
                scope.launch {
                    val result = account.links.join(joinLink, chatId)
                    joining = false
                    when (result) {
                        is LinkJoin.Failed -> showNotification(result.error.text(context))
                        LinkJoin.RequestSubmitted -> showNotification(context.getString(R.string.max_link_join_request_submitted))
                        is LinkJoin.Joined -> if (channel) showNotification(subscribed)
                    }
                }
            }
        }
        val peerMiniApp = peerIsBot && account.contacts.knownMiniApp(peerId) == true
        val botCommands = remember(chatId) { BotCommandsState(scope, SdkBotCommands(SdkRuntime.calls)) }
        LaunchedEffect(peerIsBot, controller.meta?.type) {
            if (peerIsBot || controller.meta?.type == "CHAT") botCommands.load(chatId)
        }
        LaunchedEffect(botCommands, controller.composer.text, controller.editing) {
            botCommands.follow(if (controller.editing == null) controller.composer.text else "")
        }
        if (!controller.search.active && !joinable && botStartDue) {
            PillBar(label = stringResource(R.string.bot_start)) {
                if (botStartPending) return@PillBar
                botStartPending = true
                scope.launch { startBot(null) }
            }
        }
        if (!controller.search.active && !joinable && !botStartDue && readOnlyChannel) {
            val muted = (listed.firstOrNull { it.id == chatId } ?: archivedChats.firstOrNull { it.id == chatId })
                ?.isMuted == true
            ChannelMuteBar(muted = muted, onToggle = rememberToggleMute(chatId, muted))
        }
        if (!controller.search.active && !joinable && !botStartDue && !readOnlyChannel) {
        if (controller.meta?.type == "DIALOG") {
            E2eeBanner(chatId, controller.meta?.title.orEmpty()) { pushEncryptionScreen(navigator, chatId, "DIALOG") }
        }
        MentionPanel(controller.mentions, onSelect = controller::insertMention)
        BotCommandPanel(botCommands) { command ->
            controller.onComposerChanged(TextFieldValue(command.text))
            controller.send()
        }
        val replyTarget = controller.replyTo
        val editTarget = controller.editing
        val replyTitle = replyTarget?.let { senderLabel(it, controller.myId) }
        val replySubtitle = replyTarget?.let { it.text.ifEmpty { it.attachPreview?.label().orEmpty() } }
        val editTitle = stringResource(R.string.msg_edit_title)
        ComposerBar(
            context = when {
                replyTarget != null -> {
                    {
                        ComposerContextBar(
                            icon = Symbols.reply,
                            title = replyTitle.orEmpty(),
                            subtitle = replySubtitle.orEmpty(),
                            onClose = controller::cancelReply,
                        )
                    }
                }
                editTarget != null -> {
                    {
                        ComposerContextBar(
                            icon = Symbols.edit,
                            title = editTitle,
                            subtitle = editTarget.text,
                            onClose = controller::cancelEditing,
                        )
                    }
                }
                else -> null
            },
            value = controller.composer,
            formattingRevision = controller.formattingRevision,
            formatRanges = controller.formatting.ranges(),
            onValueChange = controller::onComposerChanged,
            onToggleFormat = controller::toggleFormat,
            isFormatActive = controller::isFormatActive,
            onSend = {
                flightFrom = composerFieldBounds
                controller.send()
            },
            onFieldBounds = { composerFieldBounds = it },
            onSchedule = { if (controller.editing == null) schedulePicker = true },
            onStickers = stickerPanel.composerToggle(composerFocus),
            stickersShown = stickerPanel.shown,
            fieldFocus = composerFocus,
            onFieldFocused = stickerPanel::yieldToKeyboard,
            onAttach = { attachSheet = true },
            onCommands = if (botCommands.available && controller.editing == null) {
                {
                    controller.onComposerChanged(TextFieldValue("/", TextRange(1)))
                    runCatching { composerFocus.requestFocus() }
                }
            } else {
                null
            },
            onMiniApp = if (peerMiniApp && controller.editing == null) {
                {
                    val name = account.contacts.get(peerId)?.name?.ifBlank { null } ?: controller.meta?.title ?: miniAppFallback
                    navigator?.openMiniApp(peerId, name, chatId = chatId)
                }
            } else {
                null
            },
            voice = voiceRecord,
            note = videoNote,
            bottom = {
                StickerPanelSlot(stickerPanel) {
                    StickerPanel(
                        state = stickerPanel,
                        peek = stickerPeek,
                        onSend = controller::sendSticker,
                        onEmoji = { animoji ->
                            controller.insertAnimoji(animoji)
                            account.animoji.noteUsed(animoji)
                            Haptics.selection(chatView)
                        },
                        onOpenSettings = {
                            stickerPanel.hide()
                            navigator?.push("StickerSettings") { StickerSettingsScreen(onBack = { navigator.pop() }) }
                        },
                        onOpenSets = {
                            stickerPanel.hide()
                            navigator?.push("StickerSets") { StickerSetsScreen(onBack = { navigator.pop() }) }
                        },
                    )
                }
            },
        )
        }
        }
        }
        }
    }
    packSheetFor?.let { id -> StickerPackSheet(stickerId = id, onDismiss = { packSheetFor = null }) }
    StickerPeekOverlay(stickerPeek) { sticker ->
        val pinned = account.stickers.isPinned(sticker.id)
        listOf(
            PeekAction(Symbols.send, sendLabel) { controller.sendSticker(sticker) },
            PeekAction(
                if (pinned) Symbols.keep_off else Symbols.push_pin,
                if (pinned) unpinLabel else pinLabel,
            ) {
                scope.launch {
                    val done = runCatching { account.stickers.setPinned(sticker.id, !pinned) }.getOrDefault(false)
                    showNotification(
                        when {
                            !done -> stickerActionFailed
                            pinned -> stickerUnpinned
                            else -> stickerPinned
                        },
                    )
                }
            },
        )
    }
    if (attachSheet) {
        DisposableEffect(videoNote) {
            videoNote.yieldCamera(true)
            onDispose { videoNote.yieldCamera(false) }
        }
        AttachmentSheet(
            title = controller.meta?.title ?: chatFallbackTitle(controller.meta?.isSavedMessages == true),
            onDismiss = { attachSheet = false },
            onSend = { send ->
                if (send.asFiles) {
                    sendStaged(send.items, send.caption) { PickedMediaStore.stageAsFile(context, it) }
                } else {
                    sendStaged(send.items, send.caption) { PickedMediaStore.stage(context, it.uri, it.isVideo) }
                }
            },
            actions = AttachmentActions(
                onPickFile = pickDocument,
                onShareLocation = {
                    if (controller.encrypted) showNotification(noEncryptLocation) else shareLocation()
                },
                onCreatePoll = {
                    if (controller.encrypted) showNotification(noEncryptPolls) else pollSheet = true
                },
                onSendContact = { contact ->
                    if (!controller.sendContact(contact)) showNotification(noEncryptContacts)
                },
            ),
        )
    }
    if (pollSheet) {
        PollCreateSheet(
            onDismiss = { pollSheet = false },
            onCreate = { draft -> if (!controller.sendPoll(draft)) showNotification(noEncryptPolls) },
        )
    }
    if (schedulePicker) {
        ModalBottomSheet(
            onDismissRequest = { schedulePicker = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            SchedulePickerSheet(
                title = scheduleTitle,
                initialMillis = null,
                onPick = ::scheduleAt,
            )
        }
    }
    actionsFor?.let { request ->
        val message = request.item.message
        val complaintSent = stringResource(R.string.chat_info_complaint_sent)
        val complaintFailed = stringResource(R.string.chat_info_complaint_failed)
        val offered = remember(message, controller.reactionSettings, reactionSet) {
            reactionSet.offered { controller.reactionSettings?.isActive != false && controller.reactionAllowed(message, it) }
        }
        MessageActionsOverlay(
            bounds = request.bounds,
            viewport = chatViewport,
            tapPoint = request.tapPoint,
            quickReactions = offered.first,
            allReactions = offered.second,
            yourReaction = message.yourReaction,
            onReact = { react(message, it) },
            loadReaders = if (controller.canShowReadBy(message)) {
                ({ controller.readers(message) })
            } else {
                null
            },
            onReaderTap = ::onSenderTap,
            actions = buildList {
                if (!message.sending && !message.failed) {
                    add(
                        MessageAction(Symbols.reply, stringResource(R.string.msg_actions_reply)) {
                            controller.startReply(message)
                        },
                    )
                }
                add(
                    MessageAction(
                        Symbols.forward,
                        stringResource(R.string.msg_actions_forward),
                    ) {
                        startForward(listOf(message))
                    },
                )
                if (message.text.isNotEmpty()) {
                    add(
                        MessageAction(
                            Symbols.content_copy,
                            stringResource(R.string.msg_actions_copy),
                        ) {
                            clipboard.setText(AnnotatedString(message.text))
                            showNotification(copied)
                        },
                    )
                }
                val chatType = controller.meta?.type
                val messageUrl = message.id.toLongOrNull()
                    ?.takeIf { !message.isControl && (chatType == "CHAT" || chatType == "CHANNEL") }
                    ?.let { MaxLink.messageUrl(chatId, it, account.chats.payloadOf(chatId)?.publicLink) }
                if (messageUrl != null) {
                    val linkCopied = stringResource(R.string.shared_link_copied)
                    add(
                        MessageAction(Symbols.link, stringResource(R.string.msg_actions_copy_link)) {
                            clipboard.setText(AnnotatedString(messageUrl))
                            showNotification(linkCopied)
                        },
                    )
                }
                if (controller.canPin(message)) {
                    val isPinned = controller.meta?.pinned?.id == message.id.toLongOrNull()
                    add(
                        MessageAction(
                            if (isPinned) Symbols.keep_off else Symbols.keep,
                            stringResource(
                                if (isPinned) R.string.msg_actions_unpin else R.string.msg_actions_pin,
                            ),
                        ) {
                            scope.launch { reportPin(controller.togglePin(message)) }
                        },
                    )
                }
                if (controller.canEdit(message)) {
                    add(
                        MessageAction(Symbols.edit, stringResource(R.string.msg_actions_edit)) {
                            controller.startEditing(message)
                        },
                    )
                }
                add(
                    MessageAction(
                        Symbols.check_circle,
                        stringResource(R.string.msg_actions_select),
                    ) {
                        controller.toggleSelection(message)
                    },
                )
                if (message.senderId != controller.myId && !message.isControl && message.id.toLongOrNull() != null) {
                    add(
                        MessageAction(
                            icon = Symbols.flag,
                            label = stringResource(R.string.msg_actions_report),
                            destructive = true,
                            opensReport = true,
                        ) {},
                    )
                }
                add(
                    MessageAction(
                        icon = Symbols.delete,
                        label = stringResource(R.string.msg_actions_delete),
                        destructive = true,
                    ) {
                        confirmDelete = listOf(message)
                    },
                )
            },
            onDismiss = { actionsFor = null },
            loadReportReasons = { account.complaints.reasonsFor(ComplaintTarget.messageIn(controller.meta?.type)) },
            onReport = { reasonId ->
                val sent = account.complaints.send(
                    ComplaintTarget.messageIn(controller.meta?.type),
                    reasonId,
                    listOf(message.id.toLong()),
                    parentId = chatId,
                )
                showNotification(if (sent) complaintSent else complaintFailed)
                sent
            },
        ) {
            MessageBubble(
                message = message,
                prev = request.item.prev,
                next = request.item.next,
                myId = controller.myId,
                chatId = controller.chatId,
                chatType = chatType,
                otherReadTime = controller.otherReadTime,
                maxBubbleWidth = request.maxBubbleWidth,
                commentCounts = commentCounts,
                voicePlayback = voicePlayback,
                notePlayback = notePlayback,
                noteMaxWidth = request.noteMaxWidth,
            )
        }
    }
    confirmDelete?.let { targets ->
        DeleteMessagesSheet(
            count = targets.size,
            canDeleteForEveryone = targets.all { it.senderId == controller.myId },
            onlyMine = controller.meta?.isSavedMessages == true,
            onDelete = { forEveryone ->
                if (controller.selecting) {
                    controller.deleteSelected(forEveryone)
                } else {
                    controller.selectOnly(targets)
                    controller.deleteSelected(forEveryone)
                }
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
        )
    }
    failedMessage?.let { message ->
        FailedMessageSheet(
            onRetry = {
                controller.retry(message)
                failedMessage = null
            },
            onDiscard = {
                controller.discard(message)
                failedMessage = null
            },
            onDismiss = { failedMessage = null },
        )
    }
    flight?.let { active ->
        val scheme = MaterialTheme.colorScheme
        SendFlightLayer(
            flight = active,
            origin = screenBounds,
            fieldColor = scheme.surface,
            fill = { item -> bubbleFill(item.message, item.prev, item.next, controller.myId, scheme) },
        ) { item, drawFill ->
            MessageBubble(
                message = item.message,
                prev = item.prev,
                next = item.next,
                myId = controller.myId,
                chatId = controller.chatId,
                chatType = chatType,
                otherReadTime = controller.otherReadTime,
                maxBubbleWidth = bubbleWidthLimit,
                drawFill = drawFill,
            )
        }
    }
    viewer?.let { request ->
        fun loaded(item: ViewerMedia): ChatMessage? =
            controller.messages.firstOrNull { it.id == item.messageId }
                ?: run {
                    showNotification(messageNotLoaded)
                    null
                }
        MediaViewerOverlay(
            request = request,
            source = viewerSource,
            onClose = { viewer = null },
            backdrop = viewerBackdrop,
            actions = MediaViewerActions(
                goToMessage = { jump(it.messageId, it.time, null) },
                forward = { item -> loaded(item)?.let { startForward(listOf(it)) } },
                delete = { item -> loaded(item)?.let { confirmDelete = listOf(it) } },
                viewAllMedia = { openInfo(null) },
            ),
        )
    }
    }
    }
}

@Composable
internal fun DateSeparator(dayStartMs: Long, modifier: Modifier = Modifier, lifted: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .then(if (lifted) Modifier.shadow(3.dp, RoundedCornerShape(12.dp)) else Modifier)
                .clip(RoundedCornerShape(12.dp))
                .background(cs.surfaceContainerHighest)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                text = formatDateLabel(dayStartMs),
                color = cs.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 14.4.sp,
                fontStyle = FontStyle.Italic,
            )
        }
    }
}

@Composable
private fun HistoryGapSeparator() {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            color = cs.onSurfaceVariant,
            strokeWidth = 2.dp,
        )
    }
}

@Composable
private fun UnreadSeparator() {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .weight(1f)
                .height(1.5.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(cs.primary.copy(alpha = 0.45f)),
        )
        Text(
            text = stringResource(R.string.chat_unread_separator),
            color = cs.primary,
            fontSize = 12.sp,
            lineHeight = 14.4.sp,
            fontWeight = FontWeight.W600,
            letterSpacing = 0.2.sp,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        Box(
            Modifier
                .weight(1f)
                .height(1.5.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(cs.primary.copy(alpha = 0.45f)),
        )
    }
}

/** The original's `_PinnedMessageBanner`: an accent rule, the title, and the preview. */
@Composable
private fun PinnedMessageBar(
    pinned: PinnedMessage,
    canUnpin: Boolean,
    onTap: () -> Unit,
    onUnpin: () -> Unit,
    onHide: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val body = pinned.preview.label()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(cs.surfaceContainerHigh)
            .drawBehind {
                drawLine(
                    cs.outlineVariant.copy(alpha = 0.4f),
                    Offset(0f, size.height),
                    Offset(size.width, size.height),
                    0.5.dp.toPx(),
                )
            }
            .clickable(onClick = onTap)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(34.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(cs.primary),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.pinned_message_title),
                color = cs.primary,
                fontSize = 14.sp,
                lineHeight = 16.8.sp,
                fontWeight = FontWeight.W600,
            )
            if (body.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = body,
                    color = cs.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 15.6.sp,
                    fontStyle = if (pinned.preview is MessagePreview.Text) {
                        FontStyle.Normal
                    } else {
                        FontStyle.Italic
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (canUnpin) {
            val unpin = stringResource(R.string.msg_actions_unpin)
            IconButton(onClick = onUnpin, modifier = Modifier.semantics { contentDescription = unpin }) {
                SymbolIcon(Symbols.keep_off, color = cs.onSurfaceVariant, size = 20.dp)
            }
        }
        val hide = stringResource(R.string.chat_hide_pin)
        IconButton(onClick = onHide, modifier = Modifier.semantics { contentDescription = hide }) {
            SymbolIcon(Symbols.close, color = cs.onSurfaceVariant, size = 20.dp)
        }
    }
}

@Composable
private fun ChatHeaderBar(
    controller: ChatController,
    sessionState: SessionState,
    onBack: () -> Unit,
    onCall: (() -> Unit)?,
    onVideoCall: (() -> Unit)?,
    onSearch: () -> Unit,
    onScheduled: () -> Unit,
    onInfo: (ProfileTransitionOrigin?) -> Unit,
    heroHidden: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val meta = controller.meta
    val title = meta?.title ?: chatFallbackTitle(meta?.isSavedMessages == true)
    val subtitle = headerStatus(controller, sessionState)
    val session = LocalAccountSession.current
    val online = meta?.type == "DIALOG" && controller.otherPresenceStatus == 1 &&
        session.contacts.knownBot(controller.chatId xor session.accountId) != true
    val encryptedChats by LocalAccountSession.current.crypto.encryptedChats
        .collectAsStateWithLifecycle()
    var avatarBounds by remember { mutableStateOf<Rect?>(null) }
    var nameBounds by remember { mutableStateOf<Rect?>(null) }
    val dialogPeerId = if (meta?.type == "DIALOG" && !meta.isSavedMessages) controller.chatId xor session.accountId else null
    LaunchedEffect(dialogPeerId) { dialogPeerId?.let { session.stories.loadPeers(listOf(it)) } }
    val storyRing = rememberStoryRing(dialogPeerId)
    val navigator = LocalScreenNavigator.current
    fun origin(): ProfileTransitionOrigin? = avatarBounds?.let {
        ProfileTransitionOrigin(avatar = it, name = nameBounds)
    }

    Column(Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).statusBarsPadding()) {
        /**
         * Below 400 dp the search button gives its place to the title, as Telegram's header keeps
         * only the call and the ⋮ — search is in the ⋮ anyway. With the scheduled clock and the call
         * shown, a 320 dp screen left the name a few letters.
         */
        var headerWidth by remember { mutableIntStateOf(0) }
        val narrow = headerWidth > 0 && with(LocalDensity.current) { headerWidth.toDp() } < NarrowHeader
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).onSizeChanged { headerWidth = it.width },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                SymbolIcon(Symbols.arrow_back, color = cs.onSurface)
            }
            Row(
                modifier = Modifier.weight(1f).clickable { onInfo(origin()) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .graphicsLayer { alpha = if (heroHidden) 0f else 1f }
                        .storyRing(storyRing, cs.outlineVariant, cs.primary, stroke = 2.dp, outset = 3.dp)
                        .let { base ->
                            val ring = storyRing ?: return@let base
                            base.clickable(interactionSource = null, indication = null) {
                                navigator?.openStories(session.accountId, listOf(ring), ring)
                            }
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .avatarFill(title)
                            .onGloballyPositioned { avatarBounds = it.boundsInRoot() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (meta?.isSavedMessages == true) {
                            SavedMessagesAvatar(36.dp)
                        } else {
                            Text(
                                text = title.firstOrNull()?.uppercase() ?: "?",
                                color = AvatarFill.Letter,
                                fontWeight = FontWeight.W600,
                                fontSize = 14.sp,
                                lineHeight = 14.4.sp,
                            )
                        }
                        if (!meta?.avatarUrl.isNullOrEmpty()) {
                            AsyncImage(
                                model = meta?.avatarUrl,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                    if (online) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(11.dp)
                                .background(OnlineGreen, CircleShape)
                                .border(2.dp, cs.surfaceContainerHigh, CircleShape),
                        )
                    }
                    if (controller.chatId in encryptedChats) {
                        EncryptionLockBadge(
                            modifier = Modifier.align(Alignment.BottomStart),
                            size = 15.dp,
                            borderColor = cs.surfaceContainerHigh,
                        )
                    } else if (meta?.type == "CHANNEL") {
                        ChannelLiveBadge(controller.chatId, cs.surfaceContainerHigh, Modifier.matchParentSize())
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            color = cs.onSurface,
                            fontSize = 16.sp,
                            lineHeight = 19.2.sp,
                            fontWeight = FontWeight.W600,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .onGloballyPositioned { nameBounds = it.boundsInRoot() },
                        )
                        if (meta?.verified == true) {
                            Spacer(Modifier.width(4.dp))
                            SymbolIcon(
                                Symbols.verified,
                                color = cs.primary,
                                size = 16.dp,
                                fill = true,
                                weight = 600,
                            )
                        }
                    }
                    if (subtitle.isNotEmpty()) {
                        val activity by controller.peerActivity.collectAsStateWithLifecycle()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (activity?.kind == ChatActivityKind.Typing) {
                                TypingDots(cs.onSurfaceVariant, Modifier.padding(end = 3.dp))
                            }
                            Text(
                                text = subtitle,
                                color = cs.onSurfaceVariant,
                                fontSize = 12.sp,
                                lineHeight = 14.4.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (controller.hasScheduled) {
                IconButton(onClick = onScheduled) {
                    SymbolIcon(Symbols.schedule, color = cs.onSurface, weight = 500)
                }
            }
            if (!narrow && onVideoCall != null) {
                val label = stringResource(R.string.preview_call_video)
                val reachable = rememberCallsReachable()
                IconButton(
                    onClick = onVideoCall,
                    enabled = reachable,
                    modifier = Modifier.semantics { contentDescription = label },
                ) {
                    SymbolIcon(Symbols.videocam, color = if (reachable) cs.onSurface else cs.onSurface.copy(alpha = DisabledAlpha))
                }
            } else if (!narrow) {
                IconButton(onClick = onSearch) {
                    SymbolIcon(Symbols.search, color = cs.onSurface)
                }
            }
            if (onCall != null) {
                val reachable = rememberCallsReachable()
                val label = stringResource(if (meta?.groupCall != null) R.string.chat_call_join else R.string.contact_profile_action_call)
                IconButton(onClick = onCall, enabled = reachable, modifier = Modifier.semantics { contentDescription = label }) {
                    SymbolIcon(Symbols.call, color = if (reachable) cs.onSurface else cs.onSurface.copy(alpha = DisabledAlpha))
                }
            }
            ChatOverflowMenu(controller, onSearch, if (narrow) onVideoCall else null)
        }
    }
}

private val NarrowHeader = 400.dp
private const val DisabledAlpha = 0.38f

@Composable
private fun chatFallbackTitle(isSavedMessages: Boolean): String = stringResource(
    if (isSavedMessages) R.string.chat_title_saved_messages else R.string.chat_title_unknown,
)

@Composable
private fun headerStatus(controller: ChatController, sessionState: SessionState): String {
    val account = LocalAccountSession.current
    val dialog = controller.meta?.type == "DIALOG"
    val peerIsBot by produceState(account.contacts.knownBot(controller.chatId xor account.accountId) ?: false, controller.chatId, dialog) {
        if (dialog) value = account.contacts.isBot(controller.chatId xor account.accountId)
    }
    val activity by controller.peerActivity.collectAsStateWithLifecycle()
    activity?.let { return chatActivityLabel(it, withNames = controller.meta?.type != "DIALOG") }
    when (sessionState) {
        SessionState.CONNECTING, SessionState.CONNECTED ->
            return stringResource(R.string.call_status_connecting)
        SessionState.DISCONNECTED -> return stringResource(R.string.chat_waiting_for_network)
        else -> {}
    }
    val meta = controller.meta ?: return ""
    return when (meta.type) {
        "CHAT" -> pluralStringResource(
            R.plurals.chat_members_count,
            meta.participantsCount,
            meta.participantsCount,
        )
        "CHANNEL" -> pluralStringResource(
            R.plurals.chat_subscribers_count,
            meta.participantsCount,
            meta.participantsCount,
        )
        else -> when {
            peerIsBot -> stringResource(R.string.contact_profile_bot)
            controller.otherPresenceStatus == 1 -> stringResource(R.string.devices_online_status)
            controller.otherPresenceStatus == 2 || controller.otherPresenceStatus == 3 ->
                stringResource(R.string.contact_profile_recently_active)
            controller.otherPresenceSeen > 0 -> formatLastSeen(controller.otherPresenceSeen)
            else -> ""
        }
    }
}

@Composable
internal fun senderLabel(message: ChatMessage, myId: Long): String {
    if (message.senderId == myId) return stringResource(R.string.playback_pill_you)
    val contacts = observedContacts()
    return contacts.get(message.senderId)?.name
        ?: stringResource(R.string.user_placeholder_name, message.senderId)
}

@Composable
internal fun ComposerContextBar(
    icon: Int,
    title: String,
    subtitle: String,
    onClose: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(icon, color = cs.primary, size = 20.dp)
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .width(2.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(cs.primary),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = cs.primary,
                fontSize = 13.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.W600,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onClose) {
            SymbolIcon(Symbols.close, color = cs.onSurfaceVariant, size = 20.dp)
        }
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    canCopy: Boolean,
    onClose: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(cs.surfaceContainerHigh)
            .statusBarsPadding()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            SymbolIcon(Symbols.close, color = cs.onSurface)
        }
        Text(
            text = stringResource(R.string.msg_selection_count, count),
            modifier = Modifier.weight(1f),
            color = cs.onSurface,
            fontSize = 17.sp,
            fontWeight = FontWeight.W600,
        )
        if (canCopy) {
            IconButton(onClick = onCopy) {
                SymbolIcon(Symbols.content_copy, color = cs.onSurface)
            }
        }
        IconButton(onClick = onForward) {
            SymbolIcon(Symbols.forward, color = cs.onSurface)
        }
        IconButton(onClick = onDelete) {
            SymbolIcon(Symbols.delete, color = cs.error)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeleteMessagesSheet(
    count: Int,
    canDeleteForEveryone: Boolean,
    onlyMine: Boolean,
    onDelete: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
        ) {
            Text(
                text = pluralStringResource(R.plurals.msg_delete_title, count, count),
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
            )
            Spacer(Modifier.height(20.dp))
            if (onlyMine || canDeleteForEveryone) {
                FilledTonalButton(
                    onClick = { onDelete(!onlyMine) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = cs.error,
                        contentColor = cs.onError,
                    ),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    Text(
                        text = stringResource(if (onlyMine) R.string.msg_actions_delete else R.string.msg_delete_for_everyone),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.W600,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            if (!onlyMine) {
                FilledTonalButton(
                    onClick = { onDelete(false) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    Text(
                        text = stringResource(R.string.msg_delete_for_me),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.W600,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.spoof_dialog_cancel), color = cs.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FailedMessageSheet(
    onRetry: () -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.send_failed_title),
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.send_failed_message),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(20.dp))
            FilledTonalButton(
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                Text(
                    text = stringResource(R.string.send_failed_retry),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.W600,
                )
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDiscard, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.send_failed_discard), color = cs.error)
            }
        }
    }
}

/**
 * The original's `ComposerPillBar` in place of the composer: a subscriber cannot post to a
 * channel, so the bottom of the screen mutes and unmutes it instead.
 */
@Composable
private fun ChannelMuteBar(muted: Boolean, onToggle: () -> Unit) {
    PillBar(
        label = stringResource(
            if (muted) R.string.notifications_fkm_enable_label else R.string.composer_input_mute_notifications,
        ),
        onTap = onToggle,
    )
}

/** The original's `ComposerPillBar`: what stands in for the composer where one cannot post. */
@Composable
private fun PillBar(label: String, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    KometPill(
        color = androidx.compose.ui.graphics.lerp(cs.surface, cs.surfaceContainerHighest, 0.92f),
        shape = RoundedCornerShape(28.dp),
        padding = PaddingValues(vertical = 16.dp),
        onTap = onTap,
        modifier = Modifier
            .navigationBarsPadding()
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .border(0.5.dp, cs.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(28.dp)),
    ) {
        Text(
            text = label,
            modifier = Modifier.fillMaxWidth(),
            color = cs.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.W500,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun ComposerBar(
    value: TextFieldValue,
    formattingRevision: Int,
    formatRanges: List<FormatRange>,
    onValueChange: (TextFieldValue) -> Unit,
    onToggleFormat: (TextFormat) -> Unit,
    isFormatActive: (TextFormat) -> Boolean,
    onSend: () -> Unit,
    onSchedule: () -> Unit,
    onStickers: () -> Unit,
    stickersShown: Boolean,
    fieldFocus: FocusRequester,
    onFieldFocused: () -> Unit,
    onAttach: () -> Unit,
    voice: VoiceRecordController,
    note: VideoNoteController,
    bottom: @Composable () -> Unit,
    sendEnabledWhenEmpty: Boolean = false,
    onFieldBounds: (Rect) -> Unit = {},
    context: (@Composable () -> Unit)? = null,
    onMiniApp: (() -> Unit)? = null,
    onCommands: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val input = value.text
    val view = LocalView.current
    val labels = ClipboardLabels(
        cut = stringResource(android.R.string.cut),
        copy = stringResource(android.R.string.copy),
        paste = stringResource(android.R.string.paste),
        selectAll = stringResource(android.R.string.selectAll),
    )
    val formatTitles = ComposerFormats.map { stringResource(composerFormatLabel(it)) }
    val toolbar = remember(view, labels) { ComposerTextToolbar(view, labels) }
    /** Read when the menu is built, so a toggle refreshes the marks without a recomposition. */
    toolbar.formats = {
        ComposerFormats.mapIndexed { index, format ->
            FormatMenuItem(
                title = formatTitles[index],
                active = isFormatActive(format),
                onSelect = { onToggleFormat(format) },
            )
        }
    }
    val styled = rememberComposerBody(
        text = input,
        ranges = formatRanges,
        revision = formattingRevision,
        accent = cs.primary,
        baseColor = cs.onSurface,
    )
    /** Staged forwards are something to send even with nothing typed. */
    val hasText = input.isNotEmpty() || sendEnabledWhenEmpty
    val recording = voice.isRecording || note.isRecording
    /** Kept past the stop, so the indicator fades out showing what was being recorded. */
    val shownRecording = remember { arrayOf<ComposerRecording>(voice) }
    if (note.isRecording) shownRecording[0] = note else if (voice.isRecording) shownRecording[0] = voice
    val recordingFade by animateFloatAsState(
        targetValue = if (recording) 1f else 0f,
        animationSpec = tween(180, easing = EaseOut),
        label = "recordingFade",
    )
    val recordingSlide by animateFloatAsState(
        targetValue = if (recording) 0f else 1f,
        animationSpec = tween(200, easing = EaseOutCubic),
        label = "recordingSlide",
    )

    val joined by animateFloatAsState(
        targetValue = if (context != null) 1f else 0f,
        animationSpec = tween(250, easing = ListItemEasing),
        label = "joined",
    )
    val fieldShape = RoundedCornerShape(
        topStart = lerp(FieldRadius, JoinRadius, joined),
        topEnd = lerp(FieldRadius, JoinRadius, joined),
        bottomStart = FieldRadius,
        bottomEnd = FieldRadius,
    )
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = ComposerSide, end = ComposerSide, bottom = ComposerBottom),
            verticalAlignment = Alignment.Bottom,
        ) {
            if (onMiniApp != null) {
                val miniAppLabel = stringResource(R.string.web_app_open_mini_app)
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(cs.primary)
                        .semantics { contentDescription = miniAppLabel }
                        .clickable(onClick = onMiniApp),
                    contentAlignment = Alignment.Center,
                ) {
                    SymbolIcon(Symbols.apps, color = cs.onPrimary, size = 24.dp)
                }
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.weight(1f).animateContentSize(tween(250, easing = ListItemEasing))) {
            if (context != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = CardRadius, topEnd = CardRadius, bottomStart = JoinRadius, bottomEnd = JoinRadius))
                        .background(cs.surfaceContainerHighest),
                ) { context() }
                Spacer(Modifier.height(JoinGap))
            }
            Box(Modifier.fillMaxWidth().clip(fieldShape).background(cs.surfaceContainerHighest)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = FieldHeight, max = 180.dp)
                    .graphicsLayer { alpha = 1f - recordingFade },
                verticalAlignment = Alignment.Bottom,
            ) {
                Box(
                    Modifier.size(FieldHeight).clip(CircleShape).clickableNoIndication(onStickers),
                    contentAlignment = Alignment.Center,
                ) {
                    ComposerMorphIcon(
                        action = if (stickersShown) ComposerAction.Keyboard else ComposerAction.Stickers,
                        color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                        size = 24.dp,
                    )
                }
                Box(Modifier.weight(1f).heightIn(min = FieldHeight), contentAlignment = Alignment.CenterStart) {
                    if (input.isEmpty()) {
                        Text(
                            text = stringResource(R.string.composer_hint),
                            color = cs.onSurfaceVariant,
                            fontSize = 16.sp,
                        )
                    }
                    CompositionLocalProvider(LocalTextToolbar provides toolbar) {
                        BasicTextField(
                            value = value,
                            onValueChange = onValueChange,
                            textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
                            cursorBrush = SolidColor(cs.primary),
                            visualTransformation = remember(styled) {
                                VisualTransformation { TransformedText(styled, OffsetMapping.Identity) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(fieldFocus)
                                .onFocusChanged { if (it.isFocused) onFieldFocused() }
                                .onGloballyPositioned { onFieldBounds(it.unclippedBounds()) }
                                .padding(vertical = 13.dp),
                        )
                    }
                }
                val attachT by animateFloatAsState(
                    targetValue = if (hasText) 0f else 1f,
                    animationSpec = tween(200),
                    label = "attach",
                )
                if (attachT > 0f && onCommands != null) {
                    val commandsLabel = stringResource(R.string.bot_commands)
                    Box(
                        modifier = Modifier
                            .width(FieldHeight * attachT)
                            .height(FieldHeight)
                            .alpha(attachT)
                            .semantics { contentDescription = commandsLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(32.dp).clip(CircleShape).clickableNoIndication(onCommands), contentAlignment = Alignment.Center) {
                            Text("/", color = cs.onSurfaceVariant.copy(alpha = 0.85f), fontSize = 20.sp, fontWeight = FontWeight.W600)
                        }
                    }
                }
                if (attachT > 0f) {
                    Box(
                        modifier = Modifier
                            .width(FieldHeight * attachT)
                            .height(FieldHeight)
                            .alpha(attachT),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.clip(CircleShape).clickableNoIndication(onAttach)) {
                            SymbolIcon(
                                Symbols.attachment,
                                color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                                size = 22.dp,
                            )
                        }
                    }
                }
            }
            if (recordingFade > 0f) {
                RecordingIndicator(
                    recording = shownRecording[0],
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            alpha = recordingFade
                            translationX = recordingSlide * RECORDING_SLIDE * size.width
                        }
                        .then(if (recording) Modifier.pointerInput(Unit) {} else Modifier),
                )
            }
            }
            }
            Spacer(Modifier.width(ButtonGap))
            ComposerActionButton(
                hasText = hasText,
                voice = voice,
                note = note,
                onSend = onSend,
                onSchedule = onSchedule,
            )
        }
        bottom()
    }
}

/**
 * The composer (deviation from the original's flat bar, the owner's pick of three drafts): the
 * field is a `surfaceContainerHighest` pill 48 dp high, the face, the text and the clip inside it,
 * over the list with no bar of its own; a reply or an edit is a card of the same colour joined to
 * its top — the two meet at 6 dp corners 2 dp apart, the field's top corners easing there over
 * 250 ms — and the accent button stands beside it, changing its shape (`ComposerActionButton`).
 */
internal val FieldHeight = 48.dp
internal val FieldRadius = 24.dp
internal val CardRadius = 20.dp
internal val JoinRadius = 6.dp
internal val JoinGap = 2.dp
internal val ComposerSide = 8.dp
internal val ComposerBottom = 10.dp
internal val ButtonGap = 8.dp

/**
 * The fade the list goes under at the bottom (Telegram's blurred one, made a plain fade of the
 * surface): it starts this far above the bars and the island and is whole this far into them.
 */
private val ComposerFadeAbove = 24.dp
private val ComposerFadeSolid = 30.dp

/**
 * The share of the field's width the recording indicator slides in from, as the original's
 * `AnimatedSlide(offset: Offset(0.06, 0))`; while it shows, the field under it takes no taps.
 */
private const val RECORDING_SLIDE = 0.06f

private fun composerFormatLabel(format: TextFormat): Int = when (format) {
    TextFormat.Strong -> R.string.composer_format_strong
    TextFormat.Emphasized -> R.string.composer_format_emphasized
    TextFormat.Underline -> R.string.composer_format_underline
    TextFormat.Strikethrough -> R.string.composer_format_strikethrough
    else -> R.string.composer_format_quote
}

@Composable
private fun Modifier.clickableNoIndication(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick,
    )

@Composable
private fun formatDateLabel(dayStartMs: Long): String = formatDaySeparator(dayStartMs)

/** Presence timestamps arrive in seconds. */
@Composable
fun formatLastSeen(secondsSinceEpoch: Long): String =
    formatLastSeenMillis(secondsSinceEpoch * 1000L)

private const val BOTTOM_SLACK_PX = 24

private const val KEYBOARD_SETTLE_MILLIS = 150L

private const val FLIGHT_WAIT_MILLIS = 1_000L

/**
 * While messages are being chosen a tap anywhere on a row only ticks it, as in Telegram's action
 * mode: without this a location card opened the map, a photo the viewer, a poll took a vote.
 */
@Composable
private fun BoxScope.SelectionTapCatcher(onToggle: () -> Unit) {
    val toggle by rememberUpdatedState(onToggle)
    Box(
        Modifier
            .matchParentSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { toggle() }, onLongPress = { toggle() }) },
    )
}

@Composable
internal fun Modifier.chatBackdrop(viewer: ViewerBackdrop, actionsVisible: Boolean): Modifier {
    val blur = remember { Animatable(0f) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        LaunchedEffect(actionsVisible) {
            blur.animateTo(if (actionsVisible) 1f else 0f, tween(if (actionsVisible) 220 else 140))
        }
    }
    return graphicsLayer {
        viewer.apply(this)
        val radius = ActionsBlurRadius.toPx() * blur.value
        renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && radius > 0f) {
            BlurEffect(radius, radius, TileMode.Clamp)
        } else null
    }
}

/** How much the chat behind a message's menu is blurred: just enough that the two do not run together. */
private val ActionsBlurRadius = 6.dp
