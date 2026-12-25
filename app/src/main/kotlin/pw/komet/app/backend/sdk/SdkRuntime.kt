package pw.komet.app.backend.sdk

import android.content.Context
import android.util.Log
import kolibri.sdk.KolibriClient
import kolibri.sdk.KolibriException
import kolibri.sdk.KolibriSdkException
import kolibri.sdk.Ksdk
import kolibri.sdk.ServerProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.SessionState
import pw.komet.app.backend.Api
import pw.komet.app.backend.NetworkMonitor
import pw.komet.app.core.coroutines.AppScope
import pw.komet.app.core.coroutines.surviving

/**
 * The one SDK client of the process and what runs beside it: its events go to [Api.pushes] and
 * [signals], its state to [Api.state], the network and the app's visibility to the client. A
 * signed-in account is kept signed in here: the SDK reconnects by itself within its budget, and
 * once that runs out (or the process starts) [keepSignedIn] restores the saved session again,
 * backing off, until it holds or the server refuses it — then [SdkSignal.Expired] is signalled.
 *
 * The client's endpoint and proxy are fixed when it is made, so changing either [close]s it and
 * the next [client] makes a new one over the same saved session.
 */
object SdkRuntime {
    private val lock = Mutex()

    @Volatile
    private var current: KolibriClient? = null
    private var pump: Job? = null
    private var supervisor: Job? = null
    private var networkWatch: Job? = null
    private lateinit var appContext: Context

    @Volatile
    private var background = true

    @Volatile
    private var signedIn = false

    val calls = SdkCalls { current }

    /** The client as it is now, for what is not an operation (a call's audio stream). */
    fun currentClient(): KolibriClient? = current

    private val _server = MutableStateFlow<ServerProbe?>(null)

    /** The server's handshake as last heard (a probe or a sign-in's first question): countries, location, VPN. */
    val server: StateFlow<ServerProbe?> = _server.asStateFlow()

    fun rememberServer(probe: ServerProbe) {
        _server.value = probe
    }

    /**
     * Whether the configured server answers as MAX's, through the configured proxy. Signed out, the SDK
     * shakes hands only and leaves the client disconnected; signed in, the connection is awaited and
     * its own handshake is answered.
     */
    suspend fun probe(context: Context, timeoutMillis: Long): ServerProbe? {
        client(context)
        if (signedIn) withTimeoutOrNull(timeoutMillis) { state.first { it == Ksdk.STATE_READY } } ?: return null
        return try {
            withTimeoutOrNull(timeoutMillis) { calls.run { clientProbeServer() } }?.also(::rememberServer)
        } catch (_: ApiException) {
            null
        }
    }

    /** The client's last `Ksdk.STATE_*`; a fresh client is idle. */
    private val clientState = MutableStateFlow(Ksdk.STATE_IDLE)
    val state: StateFlow<Int> = clientState.asStateFlow()

    private val _signals = MutableSharedFlow<SdkSignal>(extraBufferCapacity = 16)

    /** The client's state changes, events lost and the session ending; pushes go to [Api.pushes]. */
    val signals: SharedFlow<SdkSignal> = _signals.asSharedFlow()

    /** Makes the client once (again after [close]) and starts its pump; the account is not signed in here. */
    suspend fun client(context: Context): KolibriClient = lock.withLock {
        current?.let { return it }
        appContext = context.applicationContext
        val made = SdkConnection.client(appContext, SdkConnection.store(appContext))
        made.setKeepaliveMode(interactive = !background, enabled = !background)
        current = made
        clientState.value = made.state
        pump = SdkEventPump.start(AppScope, made.events) { signal -> onSignal(signal) }
        watchNetwork()
        if (signedIn) supervise()
        made
    }

    /** Whether a session is saved (signed in before), without asking the server. */
    fun hasSession(context: Context): Boolean = SdkConnection.store(context).isPresent()

    /** The account the saved session belongs to, kept beside it so a start offline knows whose cache to show. */
    fun accountId(context: Context): Long? =
        prefs(context).getLong(KEY_ACCOUNT, 0L).takeIf { it != 0L && hasSession(context) }

    fun rememberAccount(context: Context, accountId: Long) {
        prefs(context).edit().putLong(KEY_ACCOUNT, accountId).apply()
    }

    private fun forgetAccount() {
        if (::appContext.isInitialized) prefs(appContext).edit().remove(KEY_ACCOUNT).apply()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("komet_sdk", Context.MODE_PRIVATE)

    /**
     * Keeps the saved session (or the `:kolibri` one, imported once) signed in from now on. Answers
     * at once; [signals] tell how it goes.
     */
    suspend fun keepSignedIn(context: Context) {
        signedIn = true
        val made = client(context)
        Api.reportState(stateOf(made.state))
        lock.withLock { supervise() }
    }

    /** After an interactive sign-in the client is signed in already; from now on it is kept so. */
    suspend fun signedInNow(context: Context) = keepSignedIn(context)

    /** Signs out on the server, falling back to forgetting the session here. */
    suspend fun logout(timeoutMillis: Long) {
        signedIn = false
        stopSupervising()
        val active = current ?: return
        val done = runCatching { kotlinx.coroutines.withTimeout(timeoutMillis) { active.clientLogout().await() } }.isSuccess
        if (!done) runCatching { active.clientForgetSession().await() }
        forgetAccount()
        close()
    }

    /** The session is dead (refused, ended elsewhere): forgotten here without asking the server. */
    suspend fun forget() {
        signedIn = false
        stopSupervising()
        current?.let { active -> runCatching { active.clientForgetSession().await() } }
        if (current == null && ::appContext.isInitialized) runCatching { SdkConnection.store(appContext).clear() }
        forgetAccount()
        close()
    }

    /** Stops the client without signing out; the saved session stays for the next [client]. */
    suspend fun close() = withContext(Dispatchers.IO) {
        lock.withLock {
            stopSupervising()
            pump?.cancel()
            pump = null
            val closing = current
            current = null
            clientState.value = Ksdk.STATE_IDLE
            if (signedIn) Api.reportState(SessionState.DISCONNECTED)
            runCatching { closing?.close() }
        }
    }

    fun setBackground(value: Boolean) {
        background = value
        runCatching { current?.setKeepaliveMode(interactive = !value, enabled = !value) }
    }

    /** One confirmed PING; blocking, the caller holds the wake lock. True when the connection answered. */
    fun heartbeat(timeoutMillis: Long): Boolean {
        val active = current ?: return false
        return try {
            active.clientPing(timeoutMillis).result(timeoutMillis + PING_GRACE_MILLIS).acknowledged
        } catch (_: KolibriException) {
            false
        } catch (_: KolibriSdkException) {
            false
        }
    }

    private fun stopSupervising() {
        supervisor?.cancel()
        supervisor = null
    }

    private fun supervise() {
        if (supervisor?.isActive == true) return
        val context = appContext
        supervisor = AppScope.launch {
            var attempt = 0
            while (signedIn) {
                NetworkMonitor.available(context).first { it }
                val active = current ?: return@launch
                if (clientState.value !in RESTORABLE) {
                    clientState.first { it in RESTORABLE }
                    continue
                }
                try {
                    val session = SdkConnection.restore(context, active, SdkConnection.store(context)) ?: run {
                        _signals.emit(SdkSignal.Expired)
                        return@launch
                    }
                    session.userId?.toLongOrNull()?.let { rememberAccount(context, it) }
                    attempt = 0
                    clientState.first { it !in RESTORABLE }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: KolibriException) {
                    if (e.code in REFUSED) {
                        Log.w(TAG, "session refused: ${e.code}")
                        _signals.emit(SdkSignal.Expired)
                        return@launch
                    }
                    delay(RETRY_MILLIS[attempt.coerceAtMost(RETRY_MILLIS.lastIndex)])
                    attempt++
                } catch (e: KolibriSdkException) {
                    delay(RETRY_MILLIS[attempt.coerceAtMost(RETRY_MILLIS.lastIndex)])
                    attempt++
                }
            }
        }
    }

    private suspend fun onSignal(signal: SdkSignal) {
        if (signal is SdkSignal.State) {
            clientState.value = signal.code
            if (signedIn) Api.reportState(stateOf(signal.code))
            if (signal.code == Ksdk.STATE_AUTH_REQUIRED && signedIn) {
                surviving("session ended") { _signals.emit(SdkSignal.Expired) }
            }
        }
        _signals.emit(signal)
    }

    private fun watchNetwork() {
        if (networkWatch != null) return
        networkWatch = AppScope.launch {
            NetworkMonitor.available(appContext).collect { available ->
                runCatching { current?.setNetworkAvailable(available) }
            }
        }
    }

    /** How the rest of the app has always read the connection: socket up, signed in or not. */
    fun stateOf(code: Int): SessionState = when (code) {
        Ksdk.STATE_READY -> SessionState.ONLINE
        Ksdk.STATE_CONNECTED, Ksdk.STATE_HANDSHAKING, Ksdk.STATE_AUTHENTICATING, Ksdk.STATE_SYNCING -> SessionState.CONNECTED
        Ksdk.STATE_CONNECTING, Ksdk.STATE_RECONNECTING -> SessionState.CONNECTING
        else -> SessionState.DISCONNECTED
    }

    private const val TAG = "KometSdk"
    private const val KEY_ACCOUNT = "account_id"
    private const val PING_GRACE_MILLIS = 2_000L
    private val RESTORABLE = setOf(Ksdk.STATE_DISCONNECTED, Ksdk.STATE_FAILED, Ksdk.STATE_IDLE)
    private val REFUSED = setOf("authentication_required", "authentication_rejected")
    private val RETRY_MILLIS = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L)
}
