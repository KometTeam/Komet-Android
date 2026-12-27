package pw.komet.app.frontend.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pw.komet.app.R
import pw.komet.app.core.security.AppLock
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalScreenNavigator

/**
 * The archive, the original's `ChatListScreen(archiveMode: true)`: archived chats only, no
 * folders, the same multi-select with "unarchive" in place of "archive" and no pinning. It
 * closes itself once the last chat leaves it. The archive is the server's hidden folder, shared
 * with the account's other devices (deviation: the original keeps it on the device).
 */
@Composable
fun ArchiveScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val viewModel = viewModel { ChatListViewModel(account) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activities = account.activity.activities.collectAsStateWithLifecycle()
    val selection = remember { ChatSelectionState() }
    var previewing by remember { mutableStateOf<Long?>(null) }
    var hadChats by remember { mutableStateOf(false) }
    val archiveLocked by AppLock.archive.locked.collectAsStateWithLifecycle()
    val ownIndex = remember { (navigator?.depth ?: 1) - 1 }
    DisposableEffect(Unit) {
        AppLock.archive.retain()
        onDispose { AppLock.archive.release() }
    }
    LaunchedEffect(archiveLocked) {
        if (archiveLocked) navigator?.dismissFrom(ownIndex)
    }

    LaunchedEffect(state.archived.isEmpty(), state.loading) {
        if (state.archived.isNotEmpty()) hadChats = true
        if (hadChats && state.archived.isEmpty()) onBack()
    }

    fun openChat(chatId: Long) {
        navigator?.push("Chat") { ChatScreen(chatId = chatId, onBack = { navigator.pop() }) }
    }

    previewing?.let { chatId ->
        ChatPreviewCard(
            chat = state.archived.firstOrNull { it.id == chatId },
            onOpen = { openChat(chatId) },
            onDismiss = { previewing = null },
        )
    }

    Box(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            ChatListActionBar(selection = selection, chats = state.archived, archiveMode = true) {
                KometTopBar(title = stringResource(R.string.chat_list_archive), onBack = onBack)
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            ) {
                items(state.archived, key = { it.id }) { chat ->
                    val activity by remember(activities, chat.id) { derivedStateOf { activities.value[chat.id] } }
                    ChatTile(
                        chat = chat,
                        activity = activity,
                        encrypted = chat.id in state.encryptedChats,
                        selected = chat.id in selection,
                        onLongPress = { selection.toggle(chat.id) },
                        onAvatarLongPress = if (selection.active) null else ({ previewing = chat.id }),
                    ) {
                        if (selection.active) {
                            selection.toggle(chat.id)
                        } else {
                            openChat(chat.id)
                        }
                    }
                }
            }
        }
    }
}
