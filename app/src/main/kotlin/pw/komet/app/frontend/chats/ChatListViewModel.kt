package pw.komet.app.frontend.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.chats.ChatFolder
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.data.chats.MessagePreview
import pw.komet.app.data.chats.AttachmentPreview
import pw.komet.app.data.crypto.Decryption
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

    private val rows: Flow<ChatListUiState> = combine(
        chats.chats,
        chats.folders,
        chats.loaded,
        account.drafts.drafts,
    ) { _, folders, loaded, drafts ->
        ChatListUiState(
            loading = !loaded,
            folders = folders,
            chatsByFolder = folders.associate { folder ->
                folder.id to chats.chatsIn(folder).map { chat ->
                    val draft = drafts[chat.id]
                    if (chat.draft == draft) chat else chat.copy(draft = draft)
                }
            },
        )
    }

    val state: StateFlow<ChatListUiState> = rows
        .combine(chats.archivedChats) { list, archived -> list.copy(archived = archived) }
        .combine(crypto.revision) { list, _ -> readable(list) }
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
    private suspend fun readable(list: ChatListUiState): ChatListUiState {
        val encrypted = crypto.encryptedChats.value
        fun ChatPreview.wantsReading() = id in encrypted || (peerId != null && !isSavedMessages)
        return list.copy(
            chatsByFolder = list.chatsByFolder.mapValues { (_, chats) ->
                chats.map { if (it.wantsReading()) decrypted(it) else it }
            },
            archived = list.archived.map { if (it.wantsReading()) decrypted(it) else it },
            encryptedChats = encrypted,
        )
    }

    private suspend fun decrypted(chat: ChatPreview): ChatPreview {
        val session = crypto.e2ee.info(chat.id)
        if (session?.phase == E2eePhase.Established && session.verified && !chat.isVerified) {
            return decrypted(chat.copy(isVerified = true))
        }
        if (chat.draft != null) return chat
        val text = (chat.preview as? MessagePreview.Text)?.text ?: return chat
        val sender = if (chat.ownStatus != null) myId else chat.peerId
        return when (val result = crypto.decrypt(chat.id, text, sender, chat.peerId)) {
            is Decryption.Text -> chat.copy(preview = MessagePreview.Text(result.value))
            Decryption.WrongKey -> chat.copy(preview = MessagePreview.Unreadable)
            is Decryption.Ticket -> chat.copy(preview = MessagePreview.Attachment(AttachmentPreview.Photo))
            Decryption.Plain -> chat
        }
    }
}
