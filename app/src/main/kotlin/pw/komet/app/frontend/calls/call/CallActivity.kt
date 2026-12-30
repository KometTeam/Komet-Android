package pw.komet.app.frontend.calls.call

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.SurfaceRequest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import pw.komet.app.R
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.backend.session.SessionPhase
import pw.komet.app.core.calls.CallManager
import pw.komet.app.core.calls.CallPhase
import pw.komet.app.core.calls.CallState
import pw.komet.app.core.calls.CameraCaptureFailure
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.NotificationHost
import pw.komet.app.ui.theme.KometTheme

/**
 * The call's own window, over the lock screen and with the screen turned on for an incoming call;
 * it closes itself once the call has gone. Leaving it keeps the call: the ongoing notification
 * brings it back.
 */
class CallActivity : ComponentActivity() {
    private var answerOnGrant = false

    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (answerOnGrant) {
            answerOnGrant = false
            if (granted) CallManager.answer() else CallManager.decline()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handle(intent)
        setContent {
            KometTheme {
                val state by CallManager.state.collectAsState()
                LaunchedEffect(state == null) { if (state == null) finishAndRemoveTask() }
                NotificationHost(bottomPadding = 132.dp) {
                    state?.let { key(it.key) { Content(it) } }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        CallManager.screenInFront(true)
    }

    override fun onPause() {
        CallManager.screenInFront(false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_ANSWER) answer()
    }

    private fun answer() {
        if (CallManager.state.value?.phase != CallPhase.Incoming) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            CallManager.answer()
        } else {
            answerOnGrant = true
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    @Composable
    private fun Content(state: CallState) {
        val account = (SessionManager.phase.collectAsState().value as? SessionPhase.SignedIn)?.account
        val notify = LocalShowNotification.current
        val video = remember(state.phase, state.mediaEnabled) {
            if (state.mediaEnabled) CallManager.videoFor(state.key) else null
        }
        val groupPreview = remember(video, state.cameraOn, state.frontCamera) { GroupPreview() }
        var preview by remember(video) { mutableStateOf<SurfaceRequest?>(null) }
        var canFlip by rememberSaveable { mutableStateOf(false) }
        var waiting by rememberSaveable { mutableLongStateOf(0L) }
        val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val current = CallManager.state.value
            if (waiting == state.key && current?.key == state.key && current.live && !current.held &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            ) {
                if (granted) CallManager.setCamera(state.key, true) else notify(getString(R.string.call_camera_needed))
            }
            waiting = 0L
        }
        LaunchedEffect(video, state.cameraOn, state.frontCamera) {
            if (video == null || !state.cameraOn) return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                if (CallManager.videoFor(state.key) !== video || CallManager.state.value?.cameraOn != true) return@repeatOnLifecycle
                try {
                    video.capture(
                        this@CallActivity, this@CallActivity, window.decorView.display, state.frontCamera,
                        groupFrames = if (state.group != null) groupPreview::start else null,
                        onCanFlip = { canFlip = it },
                        onPreview = { preview = it },
                    )
                } catch (e: CancellationException) {
                    val current = CallManager.state.value
                    val reason = when {
                        current?.key != state.key || !current.live -> "call ended"
                        current.held -> "hold"
                        !current.cameraOn -> "camera off"
                        current.frontCamera != state.frontCamera -> "lens switch"
                        !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> "screen stopped"
                        else -> "capture cancelled"
                    }
                    Log.w("KometCall", "Camera capture stopped: $reason")
                    throw e
                } catch (e: Exception) {
                    val reason = if (e is CameraCaptureFailure) e.reason else e.javaClass.simpleName
                    Log.w("KometCall", "Camera capture stopped: $reason")
                    currentCoroutineContext().ensureActive()
                    val current = CallManager.state.value
                    if (CallManager.videoFor(state.key) === video && current?.cameraOn == true && current.frontCamera == state.frontCamera) {
                        CallManager.setCamera(state.key, false)
                        notify(getString(R.string.note_camera_unavailable))
                    }
                } finally {
                    groupPreview.stop()
                }
            }
        }
        val onCamera: () -> Unit = {
            if (state.cameraOn || ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                CallManager.setCamera(state.key, !state.cameraOn)
            } else {
                waiting = state.key
                camera.launch(Manifest.permission.CAMERA)
            }
        }
        val onFlip: (() -> Unit)? = if (canFlip) ({ CallManager.flipCamera(state.key) }) else null
        if (state.group != null) {
            GroupCallScreen(
                state, state.group, account, video = video, preview = groupPreview,
                onCamera = onCamera, onFlip = onFlip, onMinimize = ::finish,
            )
            return
        }
        val revision = account?.contacts?.revision?.collectAsState()?.value
        val contact = remember(state.peerId, revision, account) { account?.contacts?.get(state.peerId) }
        val route by CallManager.router.route.collectAsStateWithLifecycle()
        val routes by CallManager.router.available.collectAsStateWithLifecycle()
        CallScreen(
            state = state,
            name = contact?.name?.takeIf { it.isNotBlank() } ?: getString(R.string.call_unknown_name),
            avatarUrl = contact?.avatarUrl,
            route = route,
            routes = routes,
            onAnswer = ::answer,
            onDecline = CallManager::decline,
            onHangUp = CallManager::hangUp,
            onResume = CallManager::resume,
            onMute = CallManager::setMuted,
            onRoute = { CallManager.router.select(it) },
            onMinimize = ::finish,
            onCamera = onCamera,
            onFlip = onFlip,
            preview = preview,
            peerVideo = {
                if (video != null && state.peerMedia?.enabled != false) {
                    PeerVideo(video, state.key, state.peerFrame, state.peerMedia?.screenSharing == true)
                }
            },
        )
    }

    companion object {
        const val ACTION_SHOW = "pw.komet.app.call.SHOW"
        const val ACTION_ANSWER = "pw.komet.app.call.ANSWER"
    }
}
