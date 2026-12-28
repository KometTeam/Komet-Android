package pw.komet.app.frontend.chats

import pw.komet.app.frontend.widgets.Haptics
import androidx.compose.ui.platform.LocalView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.backend.text
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.info.commitChatRemoval
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.LocalShowUndo
import pw.komet.app.frontend.widgets.Symbols

/** The chat list's multi-select, the original's `_selectedChatIds`: a long press starts it. */
@Stable
class ChatSelectionState {
    val ids = mutableStateListOf<Long>()
    val active: Boolean get() = ids.isNotEmpty()

    fun toggle(id: Long) {
        if (!ids.remove(id)) ids.add(id)
    }

    fun clear() = ids.clear()

    operator fun contains(id: Long) = id in ids
}

/** Who may delete what: dialogs for oneself (or both), groups and channels only by an admin. */
enum class DeleteCategory { Personal, OwnedGroup }

/** Saved messages cannot be deleted: the server keeps them for good. */
fun AccountSession.deleteCategory(chatId: Long): DeleteCategory? {
    if (chatId == 0L) return null
    val type = chats.meta(chatId)?.type ?: return null
    return when {
        type == "DIALOG" -> DeleteCategory.Personal
        chats.isOwner(chatId) -> DeleteCategory.OwnedGroup
        else -> null
    }
}

internal enum class ChatReadAction(val icon: Int, val label: Int, val failure: Int) {
    Read(Symbols.done_all, R.string.chat_preview_mark_read, R.string.chats_mark_read_failed),
    Unread(Symbols.mark_chat_unread, R.string.msg_actions_mark_unread, R.string.chat_screen_mark_unread_failed);

    companion object {
        fun forChats(chats: List<ChatPreview>): ChatReadAction? = when {
            chats.any { it.hasUnread } -> Read
            chats.isNotEmpty() && chats.all { it.id != 0L && it.lastMessageTime > 0L } -> Unread
            else -> null
        }
    }
}

@Stable
class ChatListActions internal constructor(
    internal val mark: (List<ChatPreview>, ChatReadAction) -> Job,
    val archive: (List<ChatPreview>, Boolean) -> Unit,
    val pin: (List<ChatPreview>, Boolean) -> Unit,
    val mute: (List<ChatPreview>, Boolean) -> Unit,
    val delete: (List<ChatPreview>, Boolean) -> Unit,
    val readAll: () -> Unit,
)

@Composable
fun rememberChatListActions(selection: ChatSelectionState? = null): ChatListActions {
    val account = LocalAccountSession.current
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val showUndo = LocalShowUndo.current
    val haptics = LocalView.current
    val changeMute = rememberMuteAction { selection?.clear() }
    /**
     * The actions run on the account's scope: this composable lives in the selection's action
     * bar, which fades out as the selection clears — its own scope died ~200 ms after the tap and
     * took a pin or a mute still in flight with it.
     */
    return remember(account, selection, changeMute) {
        val resources = context.resources
        ChatListActions(
            mark = { targets, action ->
                selection?.clear()
                account.scope.launch {
                    val failed = when (action) {
                        ChatReadAction.Read -> account.chatActions.markRead(targets.filter { it.hasUnread }.map { it.id })
                        ChatReadAction.Unread -> account.chatActions.markUnread(targets.map { it.id })
                    }
                    if (failed > 0) withContext(Dispatchers.Main) {
                        showNotification(resources.getString(action.failure))
                    }
                }
            },
            archive = { targets, archived ->
                val ids = targets.map { it.id }
                selection?.clear()
                Haptics.longPress(haptics)
                account.scope.launch(Dispatchers.Main) {
                    account.chatActions.setArchived(ids, archived)?.let { showNotification(it.text(context)) }
                }
                val message = resources.getQuantityString(
                    if (archived) R.plurals.undo_chats_archived else R.plurals.undo_chats_unarchived,
                    ids.size,
                    ids.size,
                )
                showUndo(message, onCommit = {}, onUndo = {
                    account.scope.launch(Dispatchers.Main) {
                        account.chatActions.setArchived(ids, !archived)?.let { showNotification(it.text(context)) }
                    }
                })
            },
            pin = { targets, pinned ->
                val ids = targets.map { it.id }
                selection?.clear()
                account.scope.launch(Dispatchers.Main) {
                    account.chatActions.setPinned(ids, pinned)?.let { showNotification(it.error.text(context)) }
                }
            },
            mute = { targets, muted ->
                changeMute(targets.map { it.id }, muted)
            },
            delete = { targets, forAll ->
                val ids = targets.map { it.id }
                selection?.clear()
                account.chats.hold(ids)
                showUndo(
                    resources.getQuantityString(R.plurals.undo_chats_deleted, ids.size, ids.size),
                    onCommit = {
                        account.commitChatRemoval(ids, onFailure = { failed ->
                            val text = if (failed == 1) R.string.chat_delete_failed else R.string.chats_delete_failed
                            showNotification(resources.getString(text))
                        }) { account.chatActions.delete(it, forAll) }
                    },
                    onUndo = { account.chats.release(ids) },
                )
            },
            readAll = {
                val unread = account.chats.chats.value.filter { it.hasUnread }.map { it.id }
                account.scope.launch {
                    val failed = account.chatActions.markRead(unread)
                    val text = if (failed == 0) R.string.chats_all_marked_read else R.string.chats_mark_read_failed
                    withContext(Dispatchers.Main) { showNotification(resources.getString(text)) }
                }
            },
        )
    }
}

/** `_showDeleteConfirmDialog`: the sheet with the destructive button and "for everyone". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeleteChatsSheet(
    chats: List<ChatPreview>,
    category: DeleteCategory,
    onConfirm: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val single = chats.singleOrNull()
    var forAll by remember { mutableStateOf(false) }
    val title = when {
        category == DeleteCategory.Personal && single != null ->
            stringResource(R.string.chat_list_delete_chat_with, single.displayName())
        category == DeleteCategory.Personal -> stringResource(R.string.chat_list_delete_chats_count, chats.size)
        single != null -> stringResource(R.string.chat_list_delete_owned_chat, single.displayName())
        else -> stringResource(R.string.chat_list_delete_groups_for_all, chats.size)
    }
    val body = when {
        category == DeleteCategory.Personal -> stringResource(R.string.chat_list_delete_irreversible)
        single != null -> stringResource(R.string.chat_list_delete_owned_chat_body)
        else -> stringResource(R.string.chat_list_delete_cannot_undo)
    }
    val confirm = when {
        category == DeleteCategory.Personal && single != null -> stringResource(R.string.chat_info_delete_chat_title)
        category == DeleteCategory.Personal -> stringResource(R.string.chat_info_delete_chat_confirm)
        single != null -> stringResource(R.string.chat_list_delete_chat_for_all)
        else -> stringResource(R.string.chat_list_delete_for_all)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp)) {
            Text(title, color = cs.onSurface, fontSize = 18.sp, fontWeight = FontWeight.W600)
            Spacer(Modifier.height(8.dp))
            Text(body, color = cs.onSurfaceVariant, fontSize = 14.sp)
            if (category == DeleteCategory.Personal) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = forAll, onCheckedChange = { forAll = it })
                    Text(stringResource(R.string.chat_info_clear_history_for_all), color = cs.onSurface, fontSize = 15.sp)
                }
            }
            if (category == DeleteCategory.OwnedGroup && single != null) {
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Text(stringResource(R.string.channel_delete_transfer), fontSize = 14.sp, fontWeight = FontWeight.W600)
                }
            }
            Spacer(Modifier.height(if (category == DeleteCategory.OwnedGroup && single != null) 8.dp else 16.dp))
            FilledTonalButton(
                onClick = { onConfirm(forAll) },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(22.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = cs.error, contentColor = cs.onError),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                Text(confirm, fontSize = 14.sp, fontWeight = FontWeight.W600)
            }
        }
    }
}
