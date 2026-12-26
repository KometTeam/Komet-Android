package pw.komet.app.frontend.calls.call

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.backend.Api
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import pw.komet.app.R
import pw.komet.app.core.calls.CallManager
import pw.komet.app.frontend.widgets.LocalShowNotification

/**
 * Calls a person from wherever a call button is: asks for the microphone first, refuses while
 * another call is up, and opens the call screen. Null where calls are not built in.
 */
@Composable
fun rememberStartCall(): ((peerId: Long) -> Unit)? {
    if (!CallManager.supported) return null
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val busy = context.getString(R.string.calls_tab_already_in_call)
    val noMicrophone = context.getString(R.string.call_microphone_needed)
    var waiting by remember { mutableLongStateOf(0L) }
    val place by rememberUpdatedState { peerId: Long ->
        if (CallManager.state.value?.live == true) {
            CallManager.openScreen(context)
            showNotification(busy)
        } else {
            CallManager.call(context, peerId)
        }
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val peer = waiting
        waiting = 0L
        if (granted && peer != 0L) place(peer) else if (!granted) showNotification(noMicrophone)
    }
    return remember {
        { peerId: Long ->
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                place(peerId)
            } else {
                waiting = peerId
                microphone.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}

/** A call needs the server: every call button is disabled while the account is not signed in on a connection. */
@Composable
fun rememberCallsReachable(): Boolean {
    val authorized by Api.authorized.collectAsStateWithLifecycle()
    return authorized
}
