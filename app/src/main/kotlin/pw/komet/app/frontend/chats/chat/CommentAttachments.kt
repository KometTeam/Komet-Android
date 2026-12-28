package pw.komet.app.frontend.chats.chat

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.stickers.Sticker
import pw.komet.app.frontend.chats.chat.attach.AttachmentActions
import pw.komet.app.frontend.chats.chat.attach.AttachmentSheet
import pw.komet.app.frontend.chats.chat.stickers.StickerPanel
import pw.komet.app.frontend.chats.chat.stickers.StickerPanelSlot
import pw.komet.app.frontend.chats.chat.stickers.StickerPanelState
import pw.komet.app.frontend.chats.chat.stickers.StickerPeekState
import pw.komet.app.frontend.chats.chat.stickers.StickerSetsScreen
import pw.komet.app.frontend.chats.chat.stickers.StickerSettingsScreen
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.launchIfPossible

@Composable
internal fun CommentAttachments(
    visible: Boolean,
    title: String,
    caption: String,
    onDismiss: () -> Unit,
    onDocument: (CommentMedia) -> Unit,
    onGallerySend: (List<CommentMedia>, String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notify = LocalShowNotification.current
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                onDocument(PickedMediaStore.commentDocument(context, uri))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notify(context.getString(R.string.comment_media_unreadable))
            }
        }
    }
    if (visible) {
        AttachmentSheet(
            title = title,
            initialCaption = caption,
            selectionLimit = CommentMedia.MAX_ITEMS,
            onDismiss = onDismiss,
            onSend = { send ->
                onGallerySend(send.items.map { PickedMediaStore.commentGallery(it, send.asFiles) }, send.caption)
            },
            actions = AttachmentActions(onPickFile = {
                if (!files.launchIfPossible(arrayOf("*/*"))) notify(context.getString(R.string.no_app_for_action))
            }),
        )
    }
}

@OptIn(FlowPreview::class)
@Composable
internal fun CommentStickerPanel(
    panel: StickerPanelState,
    peek: StickerPeekState,
    onSticker: (Sticker) -> Unit,
    onEmoji: (String) -> Unit,
) {
    val navigator = LocalScreenNavigator.current
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    val height = with(density) { (LocalConfiguration.current.screenHeightDp.dp - PanelReservedHeight).toPx() }
    val status = WindowInsets.statusBars.getTop(density)
    SideEffect { panel.maxHeightPx = height - status }
    LaunchedEffect(panel, keyboard, density) {
        val insets = snapshotFlow { keyboard.getBottom(density).toFloat() }
        launch { insets.collect(panel::keyboardChanged) }
        insets.debounce(200L).collect(panel::keyboardSettled)
    }
    BackHandler(enabled = panel.shown && !peek.menuOpen) { panel.hide() }
    StickerPanelSlot(panel) {
        StickerPanel(
            state = panel,
            peek = peek,
            onSend = onSticker,
            onEmoji = { onEmoji(it.emoji) },
            onOpenSettings = {
                panel.hide()
                navigator?.push("StickerSettings") { StickerSettingsScreen(onBack = { navigator.pop() }) }
            },
            onOpenSets = {
                panel.hide()
                navigator?.push("StickerSets") { StickerSetsScreen(onBack = { navigator.pop() }) }
            },
        )
    }
}

private val PanelReservedHeight = 160.dp
