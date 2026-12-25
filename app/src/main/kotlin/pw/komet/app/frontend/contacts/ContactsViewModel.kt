package pw.komet.app.frontend.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.contacts.ContactEntry

data class ContactsUiState(
    val loading: Boolean = true,
    val contacts: List<ContactEntry> = emptyList(),
)

class ContactsViewModel(account: AccountSession) : ViewModel() {
    val state: StateFlow<ContactsUiState> = combine(
        account.contacts.addressBook,
        account.contacts.loaded,
    ) { contacts, loaded ->
        ContactsUiState(loading = !loaded, contacts = contacts)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContactsUiState())
}
