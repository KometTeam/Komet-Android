package pw.komet.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pw.komet.app.backend.session.SessionManager
import pw.komet.app.backend.session.SessionPhase
import pw.komet.app.core.diagnostics.FrameTracer
import pw.komet.app.core.push.LaunchRequests
import pw.komet.app.core.security.AppLock

class KometActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) take(intent)
        lifecycleScope.launch {
            SessionManager.phase.collect { phase ->
                when (phase) {
                    SessionPhase.Starting -> Unit
                    SessionPhase.SignedOut -> LaunchRequests.sessionReady(null)
                    is SessionPhase.SignedIn -> LaunchRequests.sessionReady(phase.account.accountId)
                }
            }
        }
        setContent {
            KometApp()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            lifecycleScope.launch {
                AppLock.enabled.collect { setRecentsScreenshotEnabled(!it) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /**
     * The activity is exported, so any app may hand it an intent whose extras do not even
     * unparcel — reading them threw and closed Komet. Such an intent is simply not taken.
     */
    private fun take(intent: Intent?) {
        try {
            LaunchRequests.accept(intent)
        } catch (_: RuntimeException) {
        }
    }

    override fun onUserLeaveHint() {
        AppLock.leaving()
        super.onUserLeaveHint()
    }

    override fun onStop() {
        FrameTracer.leaving(window)
        super.onStop()
    }

    override fun onPause() {
        if (!getSystemService(PowerManager::class.java).isInteractive) AppLock.leaving()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        AppLock.returned()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        FrameTracer.touch(ev)
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) AppLock.noteInteraction()
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        AppLock.noteInteraction()
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Deprecated in Java")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        AppLock.startExternal()
        try {
            @Suppress("DEPRECATION")
            super.startActivityForResult(intent, requestCode, options)
        } catch (failed: RuntimeException) {
            AppLock.externalFailed()
            throw failed
        }
    }
}
