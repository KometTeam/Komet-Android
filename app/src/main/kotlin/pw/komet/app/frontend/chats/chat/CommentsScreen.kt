package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.text
import pw.komet.app.data.chats.CommentThread
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.stickers.Sticker
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.autoplay.LocalInlineAutoplay
import pw.komet.app.frontend.chats.chat.autoplay.rememberInlineAutoplay
import pw.komet.app.frontend.chats.chat.note.VideoNotePlayback
import pw.komet.app.frontend.chats.chat.stickers.PeekAction
import pw.komet.app.frontend.chats.chat.stickers.StickerPanelState
import pw.komet.app.frontend.chats.chat.stickers.StickerPeekOverlay
import pw.komet.app.frontend.chats.chat.stickers.StickerPeekState
import pw.komet.app.frontend.chats.chat.stickers.composerToggle
import pw.komet.app.frontend.chats.chat.viewer.AccountMediaViewerSource
import pw.komet.app.frontend.chats.chat.viewer.MediaViewerOverlay
import pw.komet.app.frontend.chats.chat.viewer.MediaViewerRequest
import pw.komet.app.frontend.chats.chat.viewer.ViewerBackdrop
import pw.komet.app.frontend.chats.chat.voice.VoicePlayback
import pw.komet.app.frontend.chats.label
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.ComposerAction
import pw.komet.app.frontend.widgets.ComposerMorphIcon
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.LayoutRef
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.safeBarsPadding
import pw.komet.app.frontend.widgets.unclippedBounds
import pw.komet.app.ui.format.TextTarget
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
internal fun CommentsScreen(
    chatId: Long,
    channelName: String,
    channelAvatar: String?,
    post: ChatMessage,
    onSenderTap: (Long) -> Unit,
    onTextTarget: (TextTarget) -> Unit,
    onFileDownload: (ChatMessage, FileAttach) -> Unit,
    voicePlayback: VoicePlayback,
    notePlayback: VideoNotePlayback,
    reactionAllowed: (ChatMessage, String) -> Boolean,
    onBack: () -> Unit,
) {
    val account = LocalAccountSession.current
    val myId = account.accountId
    val model = viewModel {
        CommentsViewModel(CommentThread(chatId, post.id.toLong()), myId, account.comments, account.contacts::resolve)
    }
    val context = LocalContext.current
    val notify = LocalShowNotification.current
    LaunchedEffect(model) {
        model.start()
        model.notices.collect { notice ->
            val text = when (notice) {
                is CommentNotice.Failure -> notice.error.text(context)
                CommentNotice.DeletedByUser -> context.getString(R.string.comment_deleted_by_user)
                CommentNotice.UnknownDelivery -> context.getString(R.string.comment_delivery_unknown)
                CommentNotice.Unreadable -> context.getString(R.string.comment_media_unreadable)
            }
            notify(text)
        }
    }
    val rights by remember(account, chatId) { account.chatAdmin.commentRightsFlow(chatId) }
        .collectAsStateWithLifecycle(account.chatAdmin.rightsOf(chatId))
    val reactions by account.animoji.reactions.collectAsStateWithLifecycle()
    LaunchedEffect(account.animoji) { account.animoji.ensureReactionsLoaded() }
    val scope = rememberCoroutineScope()
    val panel = remember(scope, context) { StickerPanelState(scope, context) }
    val peek = remember { StickerPeekState() }
    val cs = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    val viewport = remember { LayoutRef(Rect.Zero) }
    val items = remember(model, model.messages) { buildItems(model.messages, 0L, emptyList(), model::identityOf) }
    val uploads by model.uploads.collectAsStateWithLifecycle()
    val pendingId = model.pendingAttachmentId
    val lastShown = remember(model) { LayoutRef(pendingId) }
    val last = remember { LayoutRef<String?>(null) }
    val latest = model.messages.lastOrNull()
    val latestIdentity = latest?.let(model::identityOf)
    SideEffect {
        if (pendingId != null && pendingId != lastShown.value) {
            lastShown.value = pendingId
            val index = items.indexOfFirst { it is MessageItem && it.identity == pendingId }
            if (index >= 0) list.requestScrollToItem(index + 1)
        } else if (latest != null && latestIdentity != last.value) {
            val end = list.layoutInfo.totalItemsCount - 1
            val atEnd = (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= end - 1
            if (last.value != null && (latest.sending || (atEnd && model.page == CommentPage.End))) {
                list.requestScrollToItem(items.size + 1)
            }
        }
        last.value = latestIdentity
    }
    var menu by remember { mutableStateOf<MessageActionsRequest?>(null) }
    var deleting by remember { mutableStateOf<ChatMessage?>(null) }
    var moderating by remember { mutableStateOf<ChatMessage?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var viewer by remember { mutableStateOf<MediaViewerRequest?>(null) }
    val viewerBackdrop = remember { ViewerBackdrop() }
    var attachments by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val original = remember(post) { post.copy(keyboard = null) }
    val channelAuthor = remember(chatId, channelName, channelAvatar) { ChannelAuthor(chatId, channelName, channelAvatar) }
    val profile by account.profile.profile.collectAsStateWithLifecycle()
    val ownsChannel by rememberUpdatedState(rights?.isOwner == true)
    val isAdmin = rights?.isAdmin == true
    fun sendSticker(sticker: Sticker) {
        panel.hide()
        model.sendSticker(sticker, ownsChannel)
    }
    val self = remember(myId, profile) { profile?.let { ChannelAuthor(myId, it.fullName, it.avatarUrl) } }
    val unavailable = stringResource(R.string.reaction_unavailable)
    fun react(message: ChatMessage, emoji: String) {
        if (reactionAllowed(message, emoji)) model.react(message, emoji) else notify(unavailable)
    }
    fun showMedia(message: ChatMessage, index: Int, origin: Rect?) {
        val media = message.media.filterNot { it.isNote }
        val selected = message.media.getOrNull(index) ?: return
        val mediaIndex = media.indexOfFirst { it === selected }
        if (mediaIndex < 0) return
        panel.hide()
        focusManager.clearFocus()
        viewer = MediaViewerRequest(
            chatId, message.id, message.senderId, message.time, message.text.ifEmpty { null },
            media, mediaIndex, origin,
            channelName.takeIf { message.id == post.id || message.asChannel },
            useChatFeed = message.id == post.id,
        )
    }
    val autoplay = rememberInlineAutoplay(chatId, notePlayback, suspended = viewer != null)
    CompositionLocalProvider(LocalSelfAuthor provides self, LocalInlineAutoplay provides autoplay) {
    Box(Modifier.fillMaxSize().background(cs.surface)) {
        Column(
            Modifier.fillMaxSize().chatBackdrop(viewerBackdrop, menu != null)
                .background(cs.surface).safeBarsPadding(WindowInsetsSides.Horizontal),
        ) {
            CommentsHeader(channelName, onBack)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val width = minOf(maxWidth * 0.75f, 560.dp)
                LazyColumn(
                    modifier = Modifier.fillMaxSize().onGloballyPositioned { viewport.value = it.unclippedBounds() },
                    state = list,
                    verticalArrangement = Arrangement.Bottom,
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    item("post") {
                        MessageBubble(
                            message = original, prev = null, next = null, myId = myId, chatType = "CHANNEL",
                            otherReadTime = 0L, maxBubbleWidth = width, chatId = chatId,
                            onTextTarget = onTextTarget, onMediaTap = ::showMedia, onFileDownload = onFileDownload,
                            voicePlayback = voicePlayback, notePlayback = notePlayback,
                            onNoteTap = { row, note -> notePlayback.toggle(chatId, row.id, note, row.senderId, row.time) },
                        )
                    }
                    items(items, key = { it.key }) { item ->
                        when (item) {
                            is MessageItem -> MessageBubble(
                                message = item.message,
                                prev = item.prev,
                                next = item.next,
                                myId = myId,
                                chatId = chatId,
                                chatType = "CHAT",
                                identity = item.identity,
                                uploadProgress = if (item.message.sending) pendingCid(item.message)?.let { uploads[it] } else null,
                                onCancelUpload = { model.cancelSend(it.id) },
                                otherReadTime = 0L,
                                maxBubbleWidth = width,
                                hidden = menu?.item?.identity == item.identity,
                                channelAuthor = channelAuthor,
                                onSenderTap = onSenderTap,
                                onTextTarget = onTextTarget,
                                onFileDownload = onFileDownload,
                                onMediaTap = ::showMedia,
                                onFailedTap = { failed = it.id },
                                onLongPress = { message, bounds, point ->
                                    if (!message.sending && !message.failed) {
                                        menu = MessageActionsRequest(item, bounds, point, width, width)
                                    }
                                },
                                onReplyTap = { _, reply ->
                                    val index = items.indexOfFirst { it is MessageItem && it.message.id == reply.messageId }
                                    if (index >= 0) scope.launch { list.animateScrollToItem(index) }
                                },
                                onReactionTap = ::react,
                                voicePlayback = voicePlayback,
                                notePlayback = notePlayback,
                                onNoteTap = { row, note -> notePlayback.toggle(chatId, row.id, note, row.senderId, row.time) },
                            )
                            is DateItem -> DateSeparator(item.dayStartMs)
                            is GapItem, UnreadItem -> Unit
                        }
                    }
                    item("page") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            when (model.page) {
                                CommentPage.Loading -> CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp))
                                CommentPage.More -> LaunchedEffect(model) { model.more() }
                                CommentPage.Retry -> TextButton(onClick = model::more) {
                                    Text(stringResource(R.string.send_failed_retry))
                                }
                                CommentPage.End -> Unit
                            }
                        }
                    }
                }
            }
            CommentComposer(
                value = model.composer,
                myId = myId,
                reply = model.reply,
                edit = model.editing,
                media = model.media,
                onAttach = {
                    panel.hide()
                    focusManager.clearFocus()
                    attachments = true
                },
                panel = panel,
                saving = model.saving,
                onChange = model::change,
                onCancel = model::cancelContext,
                onSubmit = { model.submit(ownsChannel) },
                authors = if (ownsChannel) channelAuthor to self else null,
                asChannel = model.asChannel ?: ownsChannel,
                onWriteAs = model::writeAs,
            )
            CommentStickerPanel(panel, peek, ::sendSticker) { emoji ->
                val value = model.composer
                val start = value.selection.min
                val text = value.text.replaceRange(start, value.selection.max, emoji)
                model.change(TextFieldValue(text, TextRange(start + emoji.length)))
            }
        }
        CommentAttachments(
            visible = attachments,
            title = channelName,
            caption = model.composer.text,
            onDismiss = { attachments = false },
            onDocument = model::attachDocument,
            onGallerySend = { picks, caption -> model.sendGallery(picks, caption, ownsChannel) },
        )
        val sendLabel = stringResource(R.string.chat_send_confirm_action)
        StickerPeekOverlay(peek) { sticker ->
            listOf(PeekAction(Symbols.send, sendLabel) { sendSticker(sticker) })
        }
        menu?.let { request ->
            val row = request.item
            val message = row.message
            val mine = message.senderId == myId
            val clipboard = LocalClipboardManager.current
            val copied = stringResource(R.string.message_copied)
            val (quick, allowed) = reactions.offered { reactionAllowed(message, it) }
            MessageActionsOverlay(
                bounds = request.bounds,
                viewport = viewport.value,
                tapPoint = request.tapPoint,
                actions = buildList {
                    if (model.media == null && !model.saving) {
                        add(MessageAction(Symbols.reply, stringResource(R.string.msg_actions_reply)) {
                            panel.hide()
                            model.replyTo(message)
                        })
                    }
                    if (message.text.isNotEmpty()) {
                        add(MessageAction(Symbols.content_copy, stringResource(R.string.msg_actions_copy)) {
                            clipboard.setText(AnnotatedString(message.text))
                            notify(copied)
                        })
                        if (mine && model.media == null && !model.saving) {
                            add(MessageAction(Symbols.edit, stringResource(R.string.msg_actions_edit)) {
                                panel.hide()
                                model.edit(message)
                            })
                        }
                    }
                    if (mine || isAdmin) {
                        add(MessageAction(Symbols.delete, stringResource(R.string.msg_actions_delete), destructive = true) {
                            deleting = message
                        })
                    }
                    if (isAdmin && message.canModerateAuthor(myId)) {
                        add(MessageAction(Symbols.delete, stringResource(R.string.comment_delete_by_user), destructive = true) {
                            moderating = message
                        })
                    }
                },
                quickReactions = quick,
                allReactions = allowed,
                yourReaction = message.yourReaction,
                onReact = { react(message, it) },
                loadReaders = null,
                onReaderTap = onSenderTap,
                onDismiss = { menu = null },
            ) {
                MessageBubble(
                    message, row.prev, row.next, myId, "CHAT", 0L, request.maxBubbleWidth, chatId,
                    voicePlayback = voicePlayback, notePlayback = notePlayback, channelAuthor = channelAuthor,
                )
            }
        }
        deleting?.let { message ->
            ConfirmCard(
                title = stringResource(R.string.chat_screen_delete_message_title),
                message = stringResource(R.string.chat_screen_delete_message_confirm),
                confirmLabel = stringResource(R.string.msg_delete_for_everyone),
                cancelLabel = stringResource(R.string.chat_info_action_cancel),
                destructive = true,
                onConfirm = { deleting = null; model.delete(message) },
                onDismiss = { deleting = null },
            )
        }
        moderating?.let { message ->
            ConfirmCard(
                title = stringResource(R.string.comment_delete_by_user),
                message = stringResource(R.string.comment_delete_by_user_confirm, senderLabel(message, myId)),
                confirmLabel = stringResource(R.string.msg_actions_delete),
                cancelLabel = stringResource(R.string.chat_info_action_cancel),
                destructive = true,
                onConfirm = { moderating = null; model.deleteByUser(message, isAdmin) },
                onDismiss = { moderating = null },
            )
        }
        failed?.let { id ->
            FailedMessageSheet(
                onRetry = { failed = null; model.retry(id) },
                onDiscard = { failed = null; model.discard(id) },
                onDismiss = { failed = null },
            )
        }
        viewer?.let { request ->
            MediaViewerOverlay(
                request, remember(account) { AccountMediaViewerSource(account) },
                onClose = { viewer = null }, backdrop = viewerBackdrop,
            )
        }
    }
    }
}

@Composable
private fun CommentsHeader(channelName: String, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val back = stringResource(R.string.tab_bar_back)
    Row(
        Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).safeBarsPadding(WindowInsetsSides.Top)
            .heightIn(min = 56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            SymbolIcon(Symbols.arrow_back, cs.onSurface, Modifier.clearAndSetSemantics { contentDescription = back })
        }
        Column {
            Text(
                stringResource(R.string.comments_title),
                color = cs.onSurface, style = MaterialTheme.typography.titleMedium,
                fontFamily = UnboundedFontFamily, fontWeight = FontWeight.W600,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                channelName, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CommentComposer(
    value: TextFieldValue,
    myId: Long,
    reply: ChatMessage?,
    edit: ChatMessage?,
    media: List<CommentMedia>?,
    onAttach: () -> Unit,
    panel: StickerPanelState,
    saving: Boolean,
    onChange: (TextFieldValue) -> Unit,
    onCancel: () -> Unit,
    onSubmit: () -> Unit,
    authors: Pair<ChannelAuthor, ChannelAuthor?>?,
    asChannel: Boolean,
    onWriteAs: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val target = edit ?: reply
    val canAttach = target == null && media == null && !saving
    LaunchedEffect(edit?.id, reply?.id) {
        if (target != null) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    val top = if (target == null && media == null) FieldRadius else JoinRadius
    Row(
        Modifier.fillMaxWidth()
            .padding(start = ComposerSide, end = ComposerSide, bottom = ComposerBottom),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (authors != null && edit == null) {
            CommentAuthorButton(authors.first, authors.second, asChannel, onWriteAs)
            Spacer(Modifier.width(ButtonGap))
        }
        Column(Modifier.weight(1f)) {
            if (target != null || media != null) {
                Box(Modifier.background(cs.surfaceContainerHighest, RoundedCornerShape(CardRadius, CardRadius, JoinRadius, JoinRadius))) {
                    if (media != null) {
                        val first = media.first()
                        val title = if (media.size > 1) {
                            stringResource(R.string.comment_attachment_count, media.size)
                        } else {
                            stringResource(when (first.kind) {
                                CommentMedia.Kind.Photo -> R.string.scheduled_attach_photo
                                CommentMedia.Kind.Video -> R.string.scheduled_attach_video
                                CommentMedia.Kind.File -> R.string.scheduled_attach_file
                            })
                        }
                        ComposerContextBar(Symbols.attachment, title, first.name, onCancel)
                    } else if (target != null) {
                        ComposerContextBar(
                            icon = if (edit == null) Symbols.reply else Symbols.edit,
                            title = if (edit == null) senderLabel(target, myId) else stringResource(R.string.msg_edit_title),
                            subtitle = target.text.ifEmpty { target.attachPreview?.label().orEmpty() },
                            onClose = onCancel,
                        )
                    }
                }
                Spacer(Modifier.height(JoinGap))
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = FieldHeight)
                    .background(cs.surfaceContainerHighest, RoundedCornerShape(top, top, FieldRadius, FieldRadius)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canAttach) {
                    val label = stringResource(if (panel.shown) R.string.comment_show_keyboard else R.string.comment_emoji_stickers)
                    IconButton(onClick = panel.composerToggle(focus), modifier = Modifier.semantics { contentDescription = label }) {
                        ComposerMorphIcon(
                            action = if (panel.shown) ComposerAction.Keyboard else ComposerAction.Stickers,
                            color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                        )
                    }
                }
                BasicTextField(
                    value = value,
                    onValueChange = onChange,
                    readOnly = saving,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    maxLines = 6,
                    modifier = Modifier.weight(1f).focusRequester(focus)
                        .onFocusChanged { if (it.isFocused) panel.yieldToKeyboard() }
                        .padding(start = if (canAttach) 0.dp else 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                    decorationBox = { input ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (value.text.isEmpty()) {
                                val hint = if (media == null) R.string.composer_hint_comment else R.string.attach_sheet_add_caption_hint
                                Text(stringResource(hint), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            input()
                        }
                    },
                )
                if (canAttach) {
                    val attachLabel = stringResource(R.string.scheduled_attach_generic)
                    IconButton(onClick = onAttach, modifier = Modifier.semantics { contentDescription = attachLabel }) {
                        SymbolIcon(Symbols.attachment, cs.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.width(ButtonGap))
        val label = stringResource(if (edit == null) R.string.chat_send_confirm_action else R.string.msg_actions_edit)
        val enabled = (media != null || value.text.isNotBlank()) && !saving
        FilledIconButton(onClick = onSubmit, enabled = enabled, modifier = Modifier.size(FieldHeight)) {
            if (saving) CircularProgressIndicator(Modifier.size(AuthorAvatar / 2)) else SymbolIcon(
                if (edit == null) Symbols.send else Symbols.check,
                if (enabled) cs.onPrimary else cs.onSurfaceVariant,
                Modifier.clearAndSetSemantics { contentDescription = label },
            )
        }
    }
}

@Composable
private fun CommentAuthorButton(
    channel: ChannelAuthor,
    self: ChannelAuthor?,
    asChannel: Boolean,
    onWriteAs: (Boolean) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val current = if (asChannel || self == null) channel else self
    val label = stringResource(R.string.comment_author_choose)
    Box(
        Modifier.size(FieldHeight).clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label) { open = true }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        ContactAvatar(current.name, size = AuthorAvatar, avatarUrl = current.avatarUrl)
    }
    if (open) {
        CommentAuthorSheet(channel, self, asChannel, onDismiss = { open = false }) {
            open = false
            onWriteAs(it)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentAuthorSheet(
    channel: ChannelAuthor,
    self: ChannelAuthor?,
    asChannel: Boolean,
    onDismiss: () -> Unit,
    onPick: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().selectableGroup().padding(bottom = 16.dp)) {
            Text(
                text = stringResource(R.string.comment_author_choose),
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                color = cs.onSurface,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = UnboundedFontFamily,
            )
            CommentAuthorRow(channel, stringResource(R.string.chat_forwarded_channel), asChannel) { onPick(true) }
            if (self != null) {
                CommentAuthorRow(self, stringResource(R.string.comment_author_self), !asChannel) { onPick(false) }
            }
        }
    }
}

@Composable
private fun CommentAuthorRow(author: ChannelAuthor, role: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(author.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(role) },
        leadingContent = { ContactAvatar(author.name, size = 40.dp, avatarUrl = author.avatarUrl) },
        trailingContent = { RadioButton(selected = selected, onClick = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .clip(MaterialTheme.shapes.large)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
}

private val AuthorAvatar = 40.dp
