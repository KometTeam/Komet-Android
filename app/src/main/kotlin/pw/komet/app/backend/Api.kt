package pw.komet.app.backend

import android.content.Context
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kolibri.sdk.ServerProbe
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.sdk.SdkRuntime

/** How the app reads its connection: down, on the way, socket up (signed in or not), signed in. */
enum class SessionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ONLINE,
}

/**
 * What the rest of the app hears of the connection, which [SdkRuntime] holds: its state, whether
 * the account is signed in on it (the LOGIN it read applied), and the server's pushes.
 */
object Api {
    private val _state = MutableStateFlow(SessionState.DISCONNECTED)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** True once the LOGIN of the current connection is applied; reset when it goes. */
    private val _authorized = MutableStateFlow(false)
    val authorized: StateFlow<Boolean> = _authorized.asStateFlow()

    fun setAuthorized(value: Boolean) {
        _authorized.value = value
    }

    /** The SDK client's state, as [SdkRuntime] reads it. */
    fun reportState(state: SessionState) {
        _state.value = state
    }

    private val _pushes = MutableSharedFlow<ServerPush>(extraBufferCapacity = 64)

    /** Server-initiated packets (NOTIF_MESSAGE 128, NOTIF_MARK 130, NOTIF_PRESENCE 132, ...). */
    val pushes: SharedFlow<ServerPush> = _pushes.asSharedFlow()

    /** A push read off the SDK's events ([pw.komet.app.backend.sdk.SdkEventPump]). */
    suspend fun deliver(push: ServerPush) = _pushes.emit(push)

    val isOnline: Boolean get() = _state.value == SessionState.ONLINE

    /** Makes the SDK's client if there is none; signing in is [SdkRuntime]'s. */
    suspend fun ensureConnected(context: Context) {
        SdkRuntime.client(context)
    }

    /** The server's handshake as last heard: registration countries, the IP's country, VPN. */
    val server: StateFlow<ServerProbe?> get() = SdkRuntime.server

    /** Whether the configured server and proxy answer; null when they do not within [timeoutMillis]. */
    suspend fun probe(context: Context, timeoutMillis: Long = PROBE_TIMEOUT_MILLIS): ServerProbe? =
        SdkRuntime.probe(context, timeoutMillis)

    /** Stops the client without signing out: a new endpoint or proxy is read by the next one. */
    suspend fun disconnect() = SdkRuntime.close()

    fun setBackground(value: Boolean) = SdkRuntime.setBackground(value)

    /** One confirmed PING; blocking. */
    fun heartbeat(timeoutMillis: Long): Boolean = SdkRuntime.heartbeat(timeoutMillis)
}

private const val PROBE_TIMEOUT_MILLIS = 15_000L
