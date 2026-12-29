package pw.komet.app.frontend.calls.call

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import pw.komet.app.R
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.backend.session.SessionPhase
import pw.komet.app.core.calls.CallManager
import pw.komet.app.core.calls.CallPhase
import pw.komet.app.core.calls.CallState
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
            if (granted) CallManager.answer(this) else CallManager.decline()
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
                state?.let { Content(it) }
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
            CallManager.answer(this)
        } else {
            answerOnGrant = true
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    @Composable
    private fun Content(state: CallState) {
        val account = (SessionManager.phase.collectAsState().value as? SessionPhase.SignedIn)?.account
        if (state.group != null) {
            NotificationHost {
                GroupCallScreen(state, state.group, account, onMinimize = ::finish)
            }
            return
        }
        val revision = account?.contacts?.revision?.collectAsState()?.value
        val contact = remember(state.peerId, revision, account) { account?.contacts?.get(state.peerId) }
        val route by CallManager.router.route.collectAsState()
        val routes by CallManager.router.available.collectAsState()
        CallScreen(
            state = state,
            name = contact?.name?.takeIf { it.isNotBlank() } ?: getString(R.string.call_unknown_name),
            avatarUrl = contact?.avatarUrl,
            route = route,
            routes = routes,
            onAnswer = ::answer,
            onDecline = CallManager::decline,
            onHangUp = CallManager::hangUp,
            onMute = CallManager::setMuted,
            onRoute = { CallManager.router.select(it) },
            onMinimize = ::finish,
        )
    }

    companion object {
        const val ACTION_SHOW = "pw.komet.app.call.SHOW"
        const val ACTION_ANSWER = "pw.komet.app.call.ANSWER"
    }
}
