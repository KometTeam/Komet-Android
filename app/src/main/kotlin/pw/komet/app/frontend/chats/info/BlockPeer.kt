package pw.komet.app.frontend.chats.info

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.complaints.ComplaintTarget
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.ComplaintCard
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.LocalShowNotification

@Composable
internal fun rememberBlockPeer(chatId: Long, onBlocked: () -> Unit = {}): (ContactProfileInfo, Boolean) -> Unit {
    val account = LocalAccountSession.current
    val scope = rememberCoroutineScope()
    val notify = LocalShowNotification.current
    val blockDone = stringResource(R.string.chat_info_block_done)
    val unblockDone = stringResource(R.string.chat_info_unblock_done)
    val blockFailed = stringResource(R.string.chat_info_block_failed)
    var confirming by remember(chatId) { mutableStateOf<ContactProfileInfo?>(null) }
    var reporting by remember(chatId) { mutableStateOf<Long?>(null) }

    fun apply(peer: ContactProfileInfo, blocked: Boolean) {
        scope.launch {
            val error = account.blacklist.setBlocked(peer.id, blocked)
            notify(when {
                error != null -> blockFailed
                blocked -> blockDone
                else -> unblockDone
            })
            if (error == null && blocked) {
                onBlocked()
                if (account.complaints.offeredAfterBlock(chatId)) reporting = peer.id
            }
        }
    }

    confirming?.let { peer ->
        val name = peer.name ?: account.chats.meta(chatId)?.title ?: stringResource(R.string.user_placeholder_name, peer.id)
        ConfirmCard(
            title = stringResource(R.string.chat_info_block_confirm_title),
            message = stringResource(R.string.chat_info_block_confirm_message, name),
            confirmLabel = stringResource(R.string.chat_info_menu_block),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                confirming = null
                apply(peer, true)
            },
            onDismiss = { confirming = null },
        )
    }
    reporting?.let { id ->
        ChatComplaintCard(ComplaintTarget.USER, id) { reporting = null }
    }
    return { peer, blocked -> if (blocked) confirming = peer else apply(peer, false) }
}

@Composable
internal fun ChatComplaintCard(target: ComplaintTarget, id: Long, onDismiss: () -> Unit) {
    val account = LocalAccountSession.current
    val notify = LocalShowNotification.current
    val sent = stringResource(R.string.chat_info_complaint_sent)
    val failed = stringResource(R.string.chat_info_complaint_failed)
    ComplaintCard(
        loadReasons = { account.complaints.reasonsFor(target) },
        onSend = { reason ->
            val ok = account.complaints.send(target, reason, listOf(id))
            notify(if (ok) sent else failed)
            ok
        },
        onDismiss = onDismiss,
    )
}
