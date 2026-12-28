package pw.komet.app.frontend.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.chats.ChatFolder
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.data.chats.OwnStatus
import pw.komet.app.data.crypto.E2eePhase

data class ChatListUiState(
    val loading: Boolean = true,
    val folders: List<ChatFolder> = emptyList(),
    val chatsByFolder: Map<String, List<ChatPreview>> = emptyMap(),
    val encryptedChats: Set<Long> = emptySet(),
    val archived: List<ChatPreview> = emptyList(),
)

class ChatListViewModel(account: AccountSession) : ViewModel() {
    private val chats = account.chats
    private val crypto = account.crypto
    private val myId = account.accountId
    private val contacts = account.contacts

    private val dialogs = combine(
        chats.chats,
        chats.archivedChats,
        account.outbox.observeLatestByChat(),
    ) { main, archived, pending ->
        ChatListRows(main, archived, pending.associateBy { it.chatId })
    }.runningFold(ChatListRows()) { previous, current ->
        current.handoff(previous, account.outbox::answeredAt)
    }.drop(1)

    private val rows: Flow<ChatListUiState> = combine(
        dialogs,
        chats.folders,
        chats.loaded,
        account.drafts.drafts,
        crypto.revision,
    ) { dialogs, folders, loaded, drafts, _ ->
        val encrypted = crypto.encryptedChats.value
        suspend fun visible(rows: List<ChatPreview>) =
            foldChatList(rows, dialogs.pending, drafts, encrypted).map { chat ->
                val queued = chat.ownStatus == OwnStatus.SENDING || chat.ownStatus == OwnStatus.ERROR
                if (queued || chat.id in encrypted || (chat.peerId != null && !chat.isSavedMessages)) {
                    decrypted(chat, queued)
                } else chat
            }
        val main = visible(dialogs.main)
        ChatListUiState(
            loading = !loaded,
            folders = folders,
            chatsByFolder = folders.associate { folder -> folder.id to chats.chatsIn(folder, main) },
            archived = visible(dialogs.archive),
            encryptedChats = encrypted,
        )
    }

    val state: StateFlow<ChatListUiState> = rows
        .combine(contacts.presenceRevision) { list, _ -> withPresence(list) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatListUiState())

    /**
     * The online dot follows NOTIF_PRESENCE live, as the original's list does; the login
     * snapshot the parser read is only where it starts.
     */
    private fun withPresence(list: ChatListUiState): ChatListUiState {
        fun ChatPreview.live(): ChatPreview {
            val status = peerId?.let(contacts::presenceOf)?.status ?: return this
            val online = status == 1
            return if (online == isOnline) this else copy(isOnline = online)
        }
        return list.copy(
            chatsByFolder = list.chatsByFolder.mapValues { (_, chats) -> chats.map { it.live() } },
            archived = list.archived.map { it.live() },
        )
    }

    /** A row shows what the chat shows: the plaintext, or that the key does not fit. */
    private suspend fun decrypted(chat: ChatPreview, queued: Boolean): ChatPreview {
        val session = crypto.e2ee.info(chat.id)
        val verified = chat.isVerified || (session?.phase == E2eePhase.Established && session.verified)
        val sender = if (chat.ownStatus != null) myId else chat.peerId
        val preview = chat.preview.readable { text ->
            if (queued) crypto.outgoingPreview(chat.id, text, chat.peerId)
            else crypto.decrypt(chat.id, text, sender, chat.peerId)
        }
        return if (preview === chat.preview && verified == chat.isVerified) chat
        else chat.copy(preview = preview, isVerified = verified)
    }
}
