package pw.komet.app.frontend.chats.info

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.core.coroutines.surviving
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.LocalShowUndo

/** The two things done to a whole chat that ask first; both the chat and its profile offer them. */
enum class ChatDanger { Delete, Clear }

internal fun AccountSession.commitChatRemoval(
    ids: List<Long>,
    onFailure: (Int) -> Unit,
    remove: suspend (Long) -> Boolean,
): Job = scope.launch {
    val failed = try {
        ids.count { id -> surviving("remove chat") { remove(id) } != true }
    } finally {
        chats.release(ids)
    }
    if (failed > 0) withContext(Dispatchers.Main) { onFailure(failed) }
}

/**
 * Removing a chat as the list does it: gone at once, every screen above the list closed, and the
 * request sent only once the undo window runs out.
 */
@Composable
fun rememberChatRemoval(chatId: Long, failure: String): (message: String, remove: suspend () -> Boolean) -> Unit {
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val showUndo = LocalShowUndo.current
    val showNotification = LocalShowNotification.current
    return { message, remove ->
        val ids = listOf(chatId)
        account.chats.hold(ids)
        navigator?.popToRoot()
        showUndo(
            message,
            { account.commitChatRemoval(ids, onFailure = { showNotification(failure) }) { remove() } },
            { account.chats.release(ids) },
        )
    }
}

/**
 * Whether the chat may be deleted at all: a dialog but Saved messages, a group or channel by its
 * owner only (MAX 26.45.0: an admin may not delete it for everyone, and the channel's confirm sits
 * beside "Transfer ownership").
 */
@Composable
fun canDeleteChat(chatId: Long, type: String?): Boolean =
    chatId != 0L && (type == "DIALOG" || LocalAccountSession.current.chats.isOwner(chatId))

/**
 * The confirm cards for [ChatDanger]: delete (in a dialog optionally for both sides) and clear
 * history (for everyone where the account may), as the original's chat and profile ask them.
 */
@Composable
fun ChatDangerConfirm(danger: ChatDanger?, chatId: Long, type: String?, onDismiss: () -> Unit) {
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val resources = LocalContext.current.resources
    val remove = rememberChatRemoval(chatId, stringResource(R.string.chat_delete_failed))
    val canActForAll = (type == "DIALOG" && chatId != 0L) || (type != "DIALOG" && account.chats.isAdmin(chatId))
    when (danger) {
        ChatDanger.Delete -> {
            val undoText = pluralStringResource(R.plurals.undo_chats_deleted, 1, 1)
            ConfirmCard(
                title = stringResource(R.string.chat_info_delete_chat_title),
                message = stringResource(R.string.chat_info_delete_chat_message),
                confirmLabel = stringResource(R.string.chat_info_delete_chat_confirm),
                cancelLabel = stringResource(R.string.chat_info_action_cancel),
                destructive = true,
                checkboxLabel = if (type == "DIALOG" && canActForAll) stringResource(R.string.chat_info_clear_history_for_all) else null,
                onConfirm = { forAll ->
                    onDismiss()
                    remove(undoText) { account.chatActions.delete(chatId, forAll || type != "DIALOG") }
                },
                onDismiss = onDismiss,
            )
        }
        ChatDanger.Clear -> ConfirmCard(
            title = stringResource(R.string.chat_info_clear_history_title),
            message = stringResource(R.string.chat_info_clear_history_message),
            confirmLabel = stringResource(R.string.chat_info_clear_history_confirm),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            checkboxLabel = if (canActForAll) stringResource(R.string.chat_info_clear_history_for_all) else null,
            onConfirm = { forAll ->
                onDismiss()
                account.scope.launch(Dispatchers.Main) {
                    val ok = account.chatActions.clearHistory(chatId, forAll)
                    showNotification(
                        resources.getString(if (ok) R.string.chat_info_clear_history_done else R.string.error_generic),
                    )
                }
            },
            onDismiss = onDismiss,
        )
        null -> Unit
    }
}
