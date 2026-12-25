package pw.komet.app.backend.session

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import pw.komet.app.backend.SessionState
import pw.komet.app.backend.Api
import pw.komet.app.backend.NetworkMonitor

/**
 * What the chat list's title says about the connection, Telegram's
 * `LaunchActivity.updateCurrentConnectionState`: no network at all, a socket being opened, an
 * open socket the account is still being signed in on, or nothing to say.
 */
enum class ConnectionStatus { WaitingForNetwork, Connecting, Updating, Connected }

fun connectionStatus(context: Context): Flow<ConnectionStatus> =
    combine(NetworkMonitor.available(context), Api.state, Api.authorized) { network, state, authorized ->
        when {
            !network -> ConnectionStatus.WaitingForNetwork
            authorized -> ConnectionStatus.Connected
            state == SessionState.CONNECTED || state == SessionState.ONLINE -> ConnectionStatus.Updating
            else -> ConnectionStatus.Connecting
        }
    }.distinctUntilChanged()
