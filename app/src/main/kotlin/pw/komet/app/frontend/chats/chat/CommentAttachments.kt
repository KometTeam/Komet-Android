package pw.komet.app.frontend.chats.chat

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.frontend.chats.chat.stickers.StickerPanel
import pw.komet.app.frontend.chats.chat.stickers.StickerPanelSlot
import pw.komet.app.frontend.chats.chat.stickers.StickerPanelState
import pw.komet.app.frontend.chats.chat.stickers.StickerPeekState
import pw.komet.app.frontend.chats.chat.stickers.StickerSetsScreen
import pw.komet.app.frontend.chats.chat.stickers.StickerSettingsScreen
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.launchIfPossible

@Composable
internal fun CommentAttachmentButton(panel: StickerPanelState, onPick: (CommentMedia) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notify = LocalShowNotification.current
    val focus = LocalFocusManager.current
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    var menu by remember { mutableStateOf(false) }
    fun picked(uri: Uri?, document: Boolean) {
        if (uri == null) return
        scope.launch {
            try {
                onPick(PickedMediaStore.commentMedia(context, uri, document))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notify(context.getString(R.string.comment_media_unreadable))
            }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked(it, false) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked(it, true) }
    val cs = MaterialTheme.colorScheme
    val label = stringResource(R.string.scheduled_attach_generic)
    Box {
        IconButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = label }) {
            SymbolIcon(Symbols.attachment, cs.onSurfaceVariant)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.attach_sheet_gallery)) },
                leadingIcon = { SymbolIcon(Symbols.photo_library, cs.onSurfaceVariant) },
                onClick = {
                    menu = false
                    panel.hide()
                    if (!gallery.launchIfPossible(PickVisualMediaRequest())) notify(context.getString(R.string.no_app_for_action))
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.scheduled_attach_file)) },
                leadingIcon = { SymbolIcon(Symbols.description, cs.onSurfaceVariant) },
                onClick = {
                    menu = false
                    panel.hide()
                    if (!files.launchIfPossible(arrayOf("*/*"))) notify(context.getString(R.string.no_app_for_action))
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.comment_emoji_stickers)) },
                leadingIcon = { SymbolIcon(Symbols.emoji_emotions, cs.onSurfaceVariant) },
                onClick = {
                    menu = false
                    val height = keyboard.getBottom(density).toFloat()
                    focus.clearFocus()
                    if (height > 0f) panel.showInPlaceOfKeyboard(height) else panel.show()
                },
            )
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
internal fun CommentStickerPanel(
    panel: StickerPanelState,
    peek: StickerPeekState,
    onSticker: (Long) -> Unit,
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
            onSend = { onSticker(it.id) },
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
