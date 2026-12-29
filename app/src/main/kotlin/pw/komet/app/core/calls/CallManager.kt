package pw.komet.app.core.calls

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import kolibri.sdk.KolibriLibrary
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.frontend.calls.call.CallActivity
import pw.komet.app.backend.sdk.SdkRuntime
import pw.komet.app.backend.sdk.SdkSignal
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.backend.session.SessionPhase
import pw.komet.app.core.coroutines.AppScope
import pw.komet.app.core.push.AppVisibility
import pw.komet.app.data.links.MaxLink

/**
 * The process's one call ([CallController]) and everything around it on Android: the SDK's
 * call events, the ringtone, the notifications, the call service, the audio route and the
 * proximity sensor. Installed once by the application.
 */
object CallManager {
    private lateinit var app: Context
    private lateinit var controller: CallController
    private lateinit var media: AndroidCallMedia
    private lateinit var ringer: CallRinger
    lateinit var router: CallAudioRouter
        private set
    private var proximity: PowerManager.WakeLock? = null
    private val pending = MutableStateFlow<CallState?>(null)
    private val inFront = MutableStateFlow(false)
    private val _ongoing = MutableStateFlow<OngoingCall?>(null)
    val ongoing: StateFlow<OngoingCall?> = _ongoing.asStateFlow()

    val state: StateFlow<CallState?> get() = if (::controller.isInitialized) controller.state else pending.asStateFlow()

    val peerLevel: StateFlow<Float> get() = media.peerLevel

    /** Whether this ABI's SDK library carries calls: 32-bit x86 is built without them. */
    val supported: Boolean by lazy { runCatching { KolibriLibrary.callsAvailable() }.getOrDefault(false) }

    fun install(context: Context) {
        if (::controller.isInitialized) return
        app = context.applicationContext
        media = AndroidCallMedia(app)
        ringer = CallRinger(app)
        router = CallAudioRouter(app)
        controller = CallController(
            scope = AppScope,
            backend = SdkCallBackend(SdkRuntime::currentClient, SdkRuntime.calls),
            media = media,
            clock = SystemClock::elapsedRealtime,
        )
        AppScope.launch {
            SdkRuntime.signals.collect { signal -> if (signal is SdkSignal.Call) controller.onEvent(signal.event) }
        }
        AppScope.launch {
            combine(controller.state, inFront, ::ongoingCall).collect { _ongoing.value = it }
        }
        AppScope.launch {
            var previous: CallState? = null
            controller.state.collect { now ->
                react(previous, now)
                previous = now
            }
        }
        AppScope.launch {
            combine(controller.state, router.route) { call, route -> call to route }
                .distinctUntilChanged()
                .collect { (call, route) -> holdProximity(call, route) }
        }
    }

    fun call(context: Context, peerId: Long, video: Boolean = false): Boolean {
        if (!supported || !controller.call(peerId, video)) return false
        router.engage(speaker = video)
        CallService.start(context)
        openScreen(context)
        return true
    }

    fun screenInFront(visible: Boolean) {
        inFront.value = visible
    }

    fun group(context: Context, target: GroupTarget, title: String?): Boolean {
        if (!supported || !controller.group(target, title)) return false
        if (state.value?.live == true) {
            router.engage(speaker = true)
            CallService.start(context)
        }
        openScreen(context)
        return true
    }

    suspend fun invite(conversationId: String): String? {
        val result = SdkRuntime.calls.run { callsLinkOf(conversationId) }
        return MaxLink.callUrl(result.takeIf { it.conversationId == conversationId }?.joinLink)
    }

    fun answer(context: Context) {
        if (state.value?.phase != CallPhase.Incoming) return
        ringer.stop()
        CallNotifications.cancelIncoming(app)
        router.engage(speaker = state.value?.video == true)
        CallService.start(context)
        controller.answer()
    }

    fun decline() = controller.decline()

    fun hangUp() = controller.hangUp()

    fun setMuted(muted: Boolean) = controller.setMuted(muted)

    fun videoFor(key: Long) = controller.videoFor(key)

    fun setCamera(key: Long, enabled: Boolean) = controller.setCamera(key, enabled)

    fun flipCamera(key: Long) = controller.flipCamera(key)

    fun setPeerFrame(key: Long, visible: Boolean) = controller.setPeerFrame(key, visible)

    fun openScreen(context: Context) {
        context.startActivity(
            Intent(context, CallActivity::class.java)
                .setAction(CallActivity.ACTION_SHOW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun peerName(context: Context): String {
        val current = state.value ?: return context.getString(R.string.call_unknown_name)
        current.group?.let { return it.title ?: context.getString(R.string.call_link_group_call) }
        val peer = current.peerId
        val account = (SessionManager.phase.value as? SessionPhase.SignedIn)?.account
        return account?.contacts?.get(peer)?.name?.takeIf { it.isNotBlank() } ?: context.getString(R.string.call_unknown_name)
    }

    private fun react(before: CallState?, now: CallState?) {
        if (now?.phase == CallPhase.Incoming && before?.key != now.key) {
            ringer.ring()
            CallNotifications.showIncoming(app, now, peerName(app))
            if (AppVisibility.visible.value) runCatching { openScreen(app) }
            AppScope.launch { resolvePeer(now.peerId) }
        }
        if (now?.phase != CallPhase.Incoming && before?.phase == CallPhase.Incoming) {
            ringer.stop()
            CallNotifications.cancelIncoming(app)
        }
        ringer.ringback(now?.phase == CallPhase.Ringing)
        if (now != null && now.live && now.phase != CallPhase.Incoming) {
            if (now.group == null && before?.videoRoute != now.videoRoute) router.videoChanged(now.videoRoute)
            if (now.group == null || before?.key != now.key || before.phase != now.phase) {
                CallNotifications.updateOngoing(app, now, peerName(app))
            }
        }
        if (now?.phase == CallPhase.Ended && before?.phase != CallPhase.Ended) {
            ringer.stop()
            if (now.end == CallEnd.Busy) ringer.busy()
            CallNotifications.cancelIncoming(app)
            router.release()
            CallService.stop(app)
        }
        if (now == null && before != null) {
            router.release()
            CallService.stop(app)
        }
    }

    private suspend fun resolvePeer(peerId: Long) {
        val account = (SessionManager.phase.value as? SessionPhase.SignedIn)?.account ?: return
        if (account.contacts.get(peerId) != null) return
        runCatching { account.contacts.resolve(setOf(peerId)) }
        val now = state.value ?: return
        if (now.peerId == peerId && now.phase == CallPhase.Incoming) CallNotifications.showIncoming(app, now, peerName(app))
    }

    @SuppressLint("WakelockTimeout")
    private fun holdProximity(call: CallState?, route: AudioRoute) {
        val wanted = call != null && call.live && call.phase != CallPhase.Incoming && !call.videoRoute && route == AudioRoute.Earpiece
        val power = app.getSystemService(PowerManager::class.java)
        if (wanted && proximity == null && power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            proximity = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "komet:call").apply { acquire() }
        } else if (!wanted) {
            proximity?.let { if (it.isHeld) it.release(if (call?.videoRoute == true) 0 else PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
            proximity = null
        }
    }
}
