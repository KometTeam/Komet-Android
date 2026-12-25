package pw.komet.app.frontend.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import pw.komet.app.backend.SessionState
import pw.komet.app.backend.Api
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.profile.UserProfile

data class SettingsUiState(
    val profile: UserProfile? = null,
    val online: Boolean = false,
)

class SettingsViewModel(account: AccountSession) : ViewModel() {
    val state: StateFlow<SettingsUiState> = combine(
        account.profile.profile,
        Api.state.map { it == SessionState.ONLINE },
    ) { profile, online ->
        SettingsUiState(profile = profile, online = online)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())
}
