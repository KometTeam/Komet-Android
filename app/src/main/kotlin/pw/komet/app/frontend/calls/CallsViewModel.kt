package pw.komet.app.frontend.calls

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.calls.CallEntry
import pw.komet.app.data.contacts.ContactRef

data class CallListItem(val entry: CallEntry, val peer: ContactRef?)

data class CallsUiState(
    val loading: Boolean = true,
    val calls: List<CallListItem> = emptyList(),
)

class CallsViewModel(account: AccountSession) : ViewModel() {
    private val contacts = account.contacts

    val state: StateFlow<CallsUiState> = combine(
        account.calls.calls,
        account.calls.loaded,
        contacts.revision,
    ) { calls, loaded, _ ->
        CallsUiState(
            loading = !loaded,
            calls = calls.map { CallListItem(it, contacts.get(it.peerId)) },
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CallsUiState())
}
