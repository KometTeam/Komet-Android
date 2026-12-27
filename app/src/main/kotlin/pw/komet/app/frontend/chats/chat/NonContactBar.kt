package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.info.ChatInfoService
import pw.komet.app.frontend.chats.info.rememberBlockPeer
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

internal fun peerWroteFirst(peer: Long, messages: List<ChatMessage>, hasMoreHistory: Boolean): Boolean =
    !hasMoreHistory && messages.firstOrNull { !it.isControl }?.senderId == peer

@Composable
internal fun NonContactBar(controller: ChatController) {
    val account = LocalAccountSession.current
    val block = rememberBlockPeer(controller.chatId, onBlocked = controller::dismissNonContactBar)
    val peer = controller.stranger ?: return
    if (!controller.freshLoaded || controller.loadingMore || controller.gaps.isNotEmpty() ||
        !peerWroteFirst(peer.id, controller.messages, controller.hasMoreHistory)
    ) return
    val loaded by account.contacts.loaded.collectAsStateWithLifecycle()
    if (!loaded || peer.id in account.contacts.savedContactIds || account.contacts.knownBot(peer.id) == true) return
    val blocked by account.blacklist.blocked.collectAsStateWithLifecycle()
    LaunchedEffect(account, peer.id) {
        if (account.blacklist.blocked.value == null) account.blacklist.load()
    }
    if (blocked?.contains(peer.id) != false) return
    val scope = rememberCoroutineScope()
    val notify = LocalShowNotification.current
    val failed = stringResource(R.string.add_contact_error)
    val added = stringResource(R.string.nfc_contact_added)
    var adding by remember(peer.id) { mutableStateOf(false) }
    NonContactActions(
        adding = adding,
        onAdd = {
            adding = true
            scope.launch {
                val saved = ChatInfoService(account).addContact(peer)
                adding = false
                if (saved != null) controller.dismissNonContactBar()
                notify(if (saved != null) added else failed)
            }
        },
        onBlock = { block(peer, true) },
        onDismiss = controller::dismissNonContactBar,
    )
}

@Composable
private fun NonContactActions(adding: Boolean, onAdd: () -> Unit, onBlock: () -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val close = stringResource(R.string.chat_info_hide_extra)
    Row(Modifier.fillMaxWidth().background(cs.surfaceContainerHigh), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onAdd, enabled = !adding, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.nfc_add_contact))
        }
        TextButton(onClick = onBlock, enabled = !adding, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.chat_info_menu_block), color = cs.error)
        }
        IconButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = close }) {
            SymbolIcon(Symbols.close, color = cs.onSurfaceVariant)
        }
    }
}
