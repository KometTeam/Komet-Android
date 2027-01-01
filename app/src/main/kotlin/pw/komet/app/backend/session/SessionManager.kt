package pw.komet.app.backend.session

import kolibri.sdk.Ksdk
import pw.komet.app.R
import pw.komet.app.backend.sdk.SdkLogin
import pw.komet.app.backend.sdk.SdkRuntime
import pw.komet.app.backend.sdk.SdkSignal
import kotlinx.coroutines.withTimeoutOrNull
import androidx.core.content.pm.ShortcutManagerCompat
import pw.komet.app.frontend.webapp.WebAppProfiles
import pw.komet.app.data.wallpaper.ChatWallpapers
import pw.komet.app.data.downloads.DownloadHistory
import pw.komet.app.data.storage.StorageCategory
import pw.komet.app.data.storage.StorageJanitor
import pw.komet.app.core.coroutines.surviving
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.backend.SessionState
import pw.komet.app.backend.Api
import pw.komet.app.backend.NetworkMonitor
import pw.komet.app.backend.TokenStorage
import pw.komet.app.core.coroutines.AppScope
import pw.komet.app.core.database.JsonCacheMigration
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.push.BackgroundConnection
import pw.komet.app.core.storage.ChatCache
import pw.komet.app.data.media.decodeAttachments
import pw.komet.app.data.media.PickedMediaStore

sealed interface SessionPhase {
    data object Starting : SessionPhase

    data object SignedOut : SessionPhase

    data class SignedIn(val account: AccountSession) : SessionPhase
}

/** The only place that owns the account session; the SDK signs it in ([SdkRuntime]), see [followSdk]. */
object SessionManager {
    private val _phase = MutableStateFlow<SessionPhase>(SessionPhase.Starting)
    val phase: StateFlow<SessionPhase> = _phase.asStateFlow()

    private var bootstrapJob: Job? = null
    private var reconnectJob: Job? = null
    private var cleanupJob: Job? = null
    private var signedOutJob: Job? = null

    /**
     * The session restore opened for the stored account — kept even while the phase never became
     * SignedIn (no cache, server unreachable), so a sign-in reuses or closes it instead of leaving
     * its push collectors, notifier and outbox running beside a second one.
     */
    @Volatile
    private var restoring: AccountSession? = null
    private var started = false
    private lateinit var database: KometDatabase
    private lateinit var fileCache: ChatCache

    val account: AccountSession? get() = (_phase.value as? SessionPhase.SignedIn)?.account

    private val _expiredNotice = MutableStateFlow<String?>(null)

    /** Why the account was just signed out by the server, until the UI has shown it. */
    val expiredNotice: StateFlow<String?> = _expiredNotice.asStateFlow()

    fun consumeExpiredNotice() {
        _expiredNotice.value = null
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val appContext = context.applicationContext
        bootstrapJob = AppScope.launch {
            fileCache = ChatCache(appContext)
            database = KometDatabase.get(appContext)
            startOnSdk(appContext)
        }
    }

    fun signOut(context: Context) = clearAccount(context.applicationContext, notifyServer = true, accountId = null)

    /**
     * The account the SDK's saved session holds, or the one an older build signed in through
     * `:kolibri`, imported once without a code. Its cache is shown at once; the SDK signs it in
     * behind ([SdkRuntime.keepSignedIn]) and every Ready applies the LOGIN it read ([followSdk]).
     */
    private suspend fun startOnSdk(context: Context) {
        val imported = if (SdkRuntime.hasSession(context)) null else TokenStorage.activeSession(context)?.accountId
        val accountId = SdkRuntime.accountId(context) ?: imported
        surviving("unfinished sign-out") { finishErase(context, accountId) }
        if (accountId == null) {
            _phase.value = SessionPhase.SignedOut
            followNetworkSignedOut(context)
            return
        }
        imported?.let { SdkRuntime.rememberAccount(context, it) }
        val session = openSession(context, accountId)
        restoring = session
        session.observePushes()
        surviving("cache migration") { JsonCacheMigration(database, fileCache).run(accountId) }
        surviving("session hydrate") { session.hydrate() }
        _phase.value = SessionPhase.SignedIn(session)
        followSdk(context, accountId)
        SdkRuntime.keepSignedIn(context)
    }

    /** After an interactive sign-in through [pw.komet.app.backend.sdk.SdkSignIn]: the client is Ready already. */
    suspend fun signIn(context: Context, accountId: Long): AccountSession {
        val app = context.applicationContext
        bootstrapJob?.cancel()
        cleanupJob?.join()
        signedOutJob?.cancel()
        if (!::database.isInitialized) {
            database = KometDatabase.get(app)
            fileCache = ChatCache(app)
        }
        val session = openSession(app, accountId)
        restoring = null
        session.hydrate()
        session.observePushes()
        SdkRuntime.rememberAccount(app, accountId)
        _phase.value = SessionPhase.SignedIn(session)
        followSdk(app, accountId)
        SdkRuntime.signedInNow(app)
        return session
    }

    /**
     * Every Ready of the client is a LOGIN done: its snapshot and first chat page are applied,
     * and only then is the account authorized; lost events read it again.
     * A session the server ended signs the account out.
     */
    private fun followSdk(context: Context, accountId: Long) {
        reconnectJob?.cancel()
        reconnectJob = AppScope.launch {
            launch {
                SdkRuntime.signals.collect { signal ->
                    when (signal) {
                        SdkSignal.Expired -> expireOnSdk(context)
                        SdkSignal.Lost -> if (Api.authorized.value) applySdkLogin(accountId, replay = true)
                        else -> Unit
                    }
                }
            }
            SdkRuntime.state.collectLatest { code ->
                if (code != Ksdk.STATE_READY) {
                    Api.setAuthorized(false)
                    account?.takeIf { it.accountId == accountId }?.webApps?.awaitLogin()
                    return@collectLatest
                }
                applySdkLogin(accountId)
                Api.setAuthorized(true)
            }
        }
    }

    private suspend fun applySdkLogin(accountId: Long, replay: Boolean = false) {
        val session = (account ?: restoring)?.takeIf { it.accountId == accountId } ?: return
        surviving("login snapshot") {
            val snapshot = SdkRuntime.calls.run { clientLoginSnapshot() }
            if (!replay) surviving("mini app login") {
                session.webApps.applyLogin(snapshot.generation, snapshot.config?.server)
            }
            val chats = SdkRuntime.calls.run { chatsFromLogin() }
            if (!replay) session.liveStreams.applyLogin(snapshot.generation, chats)
            session.applyLogin(SdkLogin.response(snapshot, chats))
        }
    }

    private suspend fun expireOnSdk(context: Context) {
        val leaving = (account ?: restoring)?.accountId ?: return
        _expiredNotice.value = context.getString(R.string.session_ended_signed_out)
        clearAccount(context, notifyServer = false, accountId = leaving)
    }

    /**
     * Signed out on kolibri-sdk nothing is connected until a sign-in starts, and the sign-in screen
     * takes the network for the connection: the SDK reports how the attempt goes.
     */
    private fun followNetworkSignedOut(context: Context) {
        signedOutJob?.cancel()
        signedOutJob = AppScope.launch {
            NetworkMonitor.available(context).collect { available ->
                Api.reportState(if (available) SessionState.ONLINE else SessionState.DISCONNECTED)
            }
        }
    }

    private fun clearAccount(appContext: Context, notifyServer: Boolean, accountId: Long?) {
        bootstrapJob?.cancel()
        reconnectJob?.cancel()
        reconnectJob = null
        val previous = account ?: restoring
        restoring = null
        BackgroundConnection.signedOut(appContext)
        AccountTraces.leaveNow(appContext)
        previous?.close()
        Api.setAuthorized(false)
        val leaving = previous?.accountId ?: accountId
        leaving?.let { erasePrefs(appContext).edit().putLong(KEY_PENDING_ERASE, it).apply() }
        cleanupJob = AppScope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (notifyServer) SdkRuntime.logout(LOGOUT_WAIT_MILLIS) else SdkRuntime.forget()
            followNetworkSignedOut(appContext)
            TokenStorage.clear(appContext)
            if (::fileCache.isInitialized) withContext(Dispatchers.IO) { fileCache.clearAll() }
            leaving?.let { wipe(appContext, it) }
        }
        _phase.value = SessionPhase.SignedOut
    }

    /**
     * Everything the account left on the device, not only its rows: the media caches, the
     * downloaded files and their decrypted copies, the list of downloads, its wallpapers and the
     * conversation shortcuts — a sign-out used to leave all of those to whoever had the phone
     * next. The account is marked before its token is cleared, so a process that dies half-way
     * finishes the job at the next start ([finishErase]) instead of keeping the rows for good;
     * and [signIn] waits for this, or a quick sign-in was wiped by the sign-out before it.
     */
    private suspend fun wipe(context: Context, accountId: Long) {
        surviving("outbox files") {
            database.outbox().pending(accountId).forEach { PickedMediaStore.release(decodeAttachments(it.attachments)) }
        }
        val erased = surviving("erase account") { database.eraseAccount(accountId) } != null
        surviving("clear caches") {
            StorageJanitor.clear(
                context,
                setOf(StorageCategory.PHOTOS, StorageCategory.VIDEOS, StorageCategory.VOICE, StorageCategory.FILES, StorageCategory.STICKERS),
            )
        }
        withContext(Dispatchers.Main) {
            DownloadHistory.clear(accountId)
            ChatWallpapers.clearAccount(accountId)
            surviving("mini app profile") { WebAppProfiles.delete(accountId) }
        }
        runCatching {
            val known = ShortcutManagerCompat.getShortcuts(
                context,
                ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_CACHED,
            ).map { it.id }
            ShortcutManagerCompat.removeAllDynamicShortcuts(context)
            if (known.isNotEmpty()) ShortcutManagerCompat.removeLongLivedShortcuts(context, known)
        }
        surviving("account traces") { AccountTraces.erase(context, database) }
        if (erased) erasePrefs(context).edit().remove(KEY_PENDING_ERASE).apply()
    }

    private suspend fun finishErase(context: Context, signedIn: Long?) {
        val prefs = erasePrefs(context)
        if (!prefs.contains(KEY_PENDING_ERASE)) return
        val accountId = prefs.getLong(KEY_PENDING_ERASE, 0L)
        if (accountId == signedIn) prefs.edit().remove(KEY_PENDING_ERASE).apply() else wipe(context, accountId)
    }

    private fun erasePrefs(context: Context) = context.getSharedPreferences("komet_session", Context.MODE_PRIVATE)

    private fun openSession(context: Context, accountId: Long): AccountSession {
        val existing = account ?: restoring
        if (existing != null && existing.accountId == accountId) return existing
        existing?.close()
        return AccountSession(context.applicationContext, accountId, database)
    }

    private const val LOGOUT_WAIT_MILLIS = 5_000L
    private const val KEY_PENDING_ERASE = "pending_erase"
}
