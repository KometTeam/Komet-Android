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
import androidx.compose.runtime.saveable.rememberSaveable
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
fun rememberStartCall(video: Boolean = false): ((peerId: Long) -> Unit)? {
    if (!CallManager.supported) return null
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val busy = context.getString(R.string.calls_tab_already_in_call)
    val noMicrophone = context.getString(R.string.call_microphone_needed)
    val noCamera = context.getString(R.string.call_camera_needed)
    var waiting by rememberSaveable(video) { mutableLongStateOf(0L) }
    val permissions = remember(video) {
        if (video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        else arrayOf(Manifest.permission.RECORD_AUDIO)
    }
    val place by rememberUpdatedState { peerId: Long ->
        if (CallManager.state.value?.live == true) {
            CallManager.openScreen(context)
            showNotification(busy)
        } else if (Api.authorized.value) {
            CallManager.call(context, peerId, video)
        }
    }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val peer = waiting
        waiting = 0L
        if (peer != 0L) when {
            grants[Manifest.permission.RECORD_AUDIO] != true -> showNotification(noMicrophone)
            video && grants[Manifest.permission.CAMERA] != true -> showNotification(noCamera)
            else -> place(peer)
        }
    }
    return remember(permissions, context) {
        { peerId: Long ->
            if (CallManager.state.value?.live == true ||
                permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
            ) {
                place(peerId)
            } else {
                waiting = peerId
                access.launch(permissions)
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
