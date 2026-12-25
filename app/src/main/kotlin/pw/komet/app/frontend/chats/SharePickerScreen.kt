package pw.komet.app.frontend.chats

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.core.push.LaunchRequests
import pw.komet.app.data.media.AttachmentBatches
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LottieSlashIcon
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.data.chats.MessageCopy
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

/** What a share is, for its title: the original's `shareTitleFor` reads the same counts. */
private data class ShareKind(val photos: Int, val videos: Int, val files: Int) {
    val total: Int get() = photos + videos + files
}

private fun kindOf(context: Context, share: LaunchRequests.Share): ShareKind {
    var photos = 0
    var videos = 0
    var files = 0
    share.items.forEach { item ->
        val mime = context.contentResolver.getType(item.uri) ?: item.mime.orEmpty()
        when {
            mime.startsWith("image/") -> photos++
            mime.startsWith("video/") -> videos++
            else -> files++
        }
    }
    return ShareKind(photos, videos, files)
}

@Composable
private fun shareTitle(kind: ShareKind): String = when {
    kind.total == 0 -> stringResource(R.string.share_title_message)
    kind.photos == kind.total ->
        if (kind.photos == 1) stringResource(R.string.share_title_photo) else pluralStringResource(R.plurals.share_title_photos, kind.photos, kind.photos)
    kind.videos == kind.total ->
        if (kind.videos == 1) stringResource(R.string.paste_attach_title_video) else pluralStringResource(R.plurals.share_title_videos, kind.videos, kind.videos)
    kind.files == kind.total && kind.files == 1 -> stringResource(R.string.paste_attach_title_file)
    else -> pluralStringResource(R.plurals.share_title_files, kind.total, kind.total)
}

/** The original's `shareSubtitleFor`: up to two names, else a count. */
@Composable
private fun shareSubtitle(names: List<String>): String = when {
    names.isEmpty() -> stringResource(R.string.adaptive_shell_select_chat)
    names.size <= 2 -> stringResource(R.string.share_subtitle_to_chats, names.joinToString(", "))
    else -> pluralStringResource(R.plurals.share_subtitle_chat_count, names.size, names.size)
}

/**
 * The original's `ShareSender.send` over the outbox: every chat gets its own copy of the files —
 * the queue deletes what it has sent — split as the chat's own sends are (videos alone and
 * first, photos as one album, files one by one), the caption riding on the first message; a text
 * share sends the caption or else the shared text, sealed where the chat is encrypted and left out
 * where it cannot be. False when nothing could be staged.
 */
private suspend fun sendShare(
    context: Context,
    account: AccountSession,
    share: LaunchRequests.Share,
    chatIds: List<Long>,
    caption: String,
): Boolean {
    if (share.items.isEmpty()) {
        val text = caption.trim().ifEmpty { share.text.orEmpty().trim() }
        if (text.isEmpty()) return false
        var queued = false
        for (chatId in chatIds) {
            val body = account.crypto.outgoing(chatId, text) ?: continue
            account.outbox.enqueue(chatId, body)
            queued = true
        }
        return queued
    }
    var sent = false
    for (chatId in chatIds) {
        val staged = mutableListOf<PendingAttachment>()
        try {
            share.items.forEach { item ->
                val mime = context.contentResolver.getType(item.uri) ?: item.mime.orEmpty()
                val one = when {
                    mime.startsWith("image/") -> PickedMediaStore.stage(context, item.uri, video = false)
                    mime.startsWith("video/") -> PickedMediaStore.stage(context, item.uri, video = true)
                    else -> PickedMediaStore.stageDocument(context, item.uri)
                }
                one?.let(staged::add)
            }
            if (staged.isEmpty()) continue
            AttachmentBatches.split(staged.toList(), caption.trim()).forEach { batch ->
                account.outbox.enqueue(chatId, batch.caption, null, emptyList(), batch.attachments)
            }
            staged.clear()
            sent = true
        } finally {
            PickedMediaStore.release(staged)
        }
    }
    return sent
}

/**
 * The original's share mode of the chat list: any number of chats are ticked, and a bar with
 * what is shared, to whom, and a caption sends it to all of them. One recipient opens that chat
 * afterwards, several return to where the app was. An encrypted chat cannot be picked for files
 * — attachment encryption is not ported, and the original refuses them too — but takes text.
 */
@Composable
fun SharePickerScreen(
    share: LaunchRequests.Share,
    onBack: () -> Unit,
    onSentToOne: (Long) -> Unit,
) {
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val kind by produceState(ShareKind(0, 0, share.items.size), share, context) {
        value = withContext(Dispatchers.IO) { kindOf(context, share) }
    }
    val encryptedRefused = stringResource(R.string.share_encrypted_unsupported)
    val failed = stringResource(R.string.chat_list_share_send_failed)
    MultiChatPicker(
        title = shareTitle(kind),
        initialCaption = if (share.items.isEmpty()) share.text.orEmpty() else "",
        refuse = { chatId ->
            (share.items.isNotEmpty() && account.crypto.isEnabled(chatId)).also { if (it) showNotification(encryptedRefused) }
        },
        onBack = onBack,
    ) { targets, caption ->
        val ok = sendShare(context, account, share, targets, caption)
        when {
            !ok -> showNotification(failed)
            targets.size == 1 -> onSentToOne(targets.single())
            else -> onBack()
        }
        if (ok) targets else emptyList()
    }
}

/**
 * A mini app's share to MAX chats: its text goes to chats picked here, through
 * [ChatCryptoService.outgoing] like any shared text. [onDone] answers whether anything was sent;
 * leaving answers false. Deviation: MAX sends to one chat as it is, here to any number of them,
 * the text editable in the caption field.
 */
@Composable
fun TextSharePickerScreen(text: String, onDone: (Boolean) -> Unit) {
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val failed = stringResource(R.string.chat_list_share_send_failed)
    val share = remember(text) { LaunchRequests.Share(text, emptyList()) }
    MultiChatPicker(
        title = shareTitle(kindOf(context, share)),
        initialCaption = text,
        refuse = { false },
        onBack = { onDone(false) },
    ) { targets, caption ->
        val ok = sendShare(context, account, share, targets, caption)
        if (ok) onDone(true) else showNotification(failed)
        if (ok) targets else emptyList()
    }
}

/**
 * The original's forward picker (`ForwardSender`): the messages go to every ticked chat with
 * MSG_SEND's FORWARD link, oldest first, the comment after them as a message of its own. An
 * encrypted chat cannot be picked — the server, not the device, would supply the text. A chat
 * the forward fails in stays ticked so it can be tried again; the rest are reported. The person
 * icon sends copies instead (`MessageCopy`): the messages as the account's own, no sender shown —
 * refused, with the original's hint, when any of them cannot be copied (a poll, a call…).
 */
@Composable
fun ForwardMultiPickerScreen(
    request: pw.komet.app.frontend.chats.chat.ForwardRequest,
    onBack: () -> Unit,
    onSentToOne: (Long) -> Unit,
) {
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val count = request.messageIds.size
    val blocked = stringResource(R.string.e2ee_forward_blocked)
    val offline = stringResource(R.string.forward_offline)
    val unavailable = stringResource(R.string.forward_hide_sender_unavailable)
    val view = androidx.compose.ui.platform.LocalView.current
    val scope = rememberCoroutineScope()
    var hideSender by remember { mutableStateOf(false) }
    val copies by produceState<List<MessageCopy>?>(null, request) {
        value = account.messageActions.copiesOf(request.messageIds)
    }
    val cs = MaterialTheme.colorScheme
    /**
     * How many of the copies each chat already holds: a copy that failed stops that chat, which
     * stays ticked — sending again goes on from there instead of posting the delivered ones twice.
     */
    val copiesSent = remember { HashMap<Long, Int>() }
    val forwardsSent = remember { HashMap<Long, Int>() }
    MultiChatPicker(
        title = when {
            hideSender && count == 1 -> stringResource(R.string.forward_without_sender)
            hideSender -> pluralStringResource(R.plurals.forward_without_sender_count, count, count)
            count == 1 -> stringResource(R.string.forward_one_title)
            else -> pluralStringResource(R.plurals.forward_batch_title, count, count)
        },
        initialCaption = "",
        refuse = { chatId -> account.crypto.isEnabled(chatId).also { if (it) showNotification(blocked) } },
        onBack = onBack,
        headerAction = {
            IconButton(onClick = {
                if (!hideSender && copies == null) {
                    scope.launch { Haptics.error(view) }
                    showNotification(unavailable)
                } else {
                    hideSender = !hideSender
                }
            }) {
                LottieSlashIcon(
                    asset = "lottie/ic_person_on_to_off.json",
                    slashed = hideSender,
                    color = when {
                        hideSender -> cs.primary
                        copies != null -> cs.onSurfaceVariant
                        else -> cs.onSurfaceVariant.copy(alpha = 0.38f)
                    },
                    size = 20.dp,
                )
            }
        },
    ) { targets, caption ->
        if (!pw.komet.app.backend.Api.authorized.value) {
            showNotification(offline)
            return@MultiChatPicker emptyList()
        }
        val delivered = mutableListOf<Long>()
        for (chatId in targets) {
            val asCopies = copies.takeIf { hideSender }
            val error = if (asCopies != null) {
                var failure: pw.komet.app.backend.ApiError? = null
                for (index in (copiesSent[chatId] ?: 0) until asCopies.size) {
                    failure = account.messageActions.sendCopy(chatId, asCopies[index])
                    if (failure != null) break
                    copiesSent[chatId] = index + 1
                }
                failure
            } else {
                val from = forwardsSent[chatId] ?: 0
                account.messageActions.forward(chatId, request.sourceChatId, request.messageIds.drop(from)) {
                    forwardsSent[chatId] = from + it
                }
            }
            if (error == null) {
                caption.trim().takeIf { it.isNotEmpty() }?.let { account.outbox.enqueue(chatId, it) }
                delivered += chatId
            }
        }
        val failedCount = targets.size - delivered.size
        when {
            delivered.isEmpty() -> showNotification(context.getString(R.string.forward_failed))
            failedCount > 0 -> {
                showNotification(context.getString(R.string.forward_delivered_partly, delivered.size, failedCount))
            }
            targets.size == 1 -> onSentToOne(targets.single())
            else -> {
                showNotification(context.resources.getQuantityString(R.plurals.forward_delivered, delivered.size, delivered.size))
                onBack()
            }
        }
        delivered
    }
}

/**
 * The picker both share and forward use: a searchable list where any number of chats are
 * ticked, and once one is, the bar with [title], the recipients and a caption. [onSend] gets the
 * ticked chats and the caption; whatever chats it returns are unticked (delivered), the rest stay.
 */
@Composable
private fun MultiChatPicker(
    title: String,
    initialCaption: String,
    refuse: (Long) -> Boolean,
    onBack: () -> Unit,
    headerAction: (@Composable () -> Unit)? = null,
    onSend: suspend (List<Long>, String) -> List<Long>,
) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val scope = rememberCoroutineScope()
    val chats by account.chats.chats.collectAsState()
    val selected = remember { mutableStateListOf<Long>() }
    var query by remember { mutableStateOf("") }
    var caption by remember { mutableStateOf(initialCaption) }
    var sending by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val names = remember(chats, context, LocalConfiguration.current) {
        chats.associate { it.id to (it.title ?: context.getString(it.fallbackTitleResource)) }
    }
    val visible = remember(chats, query, names) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) chats else chats.filter { names[it.id].orEmpty().contains(trimmed, ignoreCase = true) }
    }

    fun toggle(chatId: Long) {
        if (sending) return
        if (!selected.remove(chatId) && !refuse(chatId)) selected.add(chatId)
    }

    fun send() {
        if (sending || selected.isEmpty()) return
        val targets = selected.toList()
        sending = true
        scope.launch {
            selected.removeAll(onSend(targets, caption))
            sending = false
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { SymbolIcon(Symbols.arrow_back, color = cs.onSurface) }
            Text(
                text = stringResource(R.string.share_target_label),
                color = cs.onSurface,
                fontSize = 20.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
            )
        }
        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(50))
                .background(cs.surfaceContainerHighest)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(Symbols.search, color = cs.outline, size = 20.dp)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp),
                cursorBrush = SolidColor(cs.primary),
                singleLine = true,
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text(stringResource(R.string.forward_picker_search_hint), color = cs.outline, fontSize = 15.sp)
                        field()
                    }
                },
            )
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(visible, key = { it.id }) { chat ->
                ChatTile(chat = chat, selected = chat.id in selected, onTap = { toggle(chat.id) })
            }
        }
        AnimatedVisibility(visible = selected.isNotEmpty(), enter = expandVertically(), exit = shrinkVertically()) {
            ShareBar(
                title = title,
                subtitle = shareSubtitle(selected.map { names[it] ?: stringResource(R.string.hub_chat_tile_title) }),
                caption = caption,
                onCaption = { caption = it },
                sending = sending,
                onSend = ::send,
                headerAction = headerAction,
            )
        }
    }
}

@Composable
private fun ShareBar(
    title: String,
    subtitle: String,
    caption: String,
    onCaption: (String) -> Unit,
    sending: Boolean,
    onSend: () -> Unit,
    headerAction: (@Composable () -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(cs.surfaceContainerHigh)
            .navigationBarsPadding(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SymbolIcon(Symbols.forward, color = cs.primary, size = 22.dp, weight = 500)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = cs.primary, fontSize = 15.sp, fontWeight = FontWeight.W600, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = cs.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            headerAction?.invoke()
        }
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                value = caption,
                onValueChange = onCaption,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(cs.surfaceContainerHighest)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
                cursorBrush = SolidColor(cs.primary),
                maxLines = 5,
                decorationBox = { field ->
                    Box {
                        if (caption.isEmpty()) Text(stringResource(R.string.forward_comment_hint), color = cs.onSurfaceVariant, fontSize = 16.sp)
                        field()
                    }
                },
            )
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(cs.primary)
                    .clickable(enabled = !sending, onClick = onSend),
                contentAlignment = Alignment.Center,
            ) {
                if (sending) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = cs.onPrimary, strokeWidth = 2.dp)
                } else {
                    SymbolIcon(Symbols.send, color = cs.onPrimary, size = 22.dp)
                }
            }
        }
    }
}
