package pw.komet.app.core.calls

import androidx.camera.core.CameraState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class CallCameraError(val code: Int, val action: Action) {
    ERROR_CAMERA_DISABLED(CameraState.ERROR_CAMERA_DISABLED, Action.Stop),
    ERROR_CAMERA_FATAL_ERROR(CameraState.ERROR_CAMERA_FATAL_ERROR, Action.Stop),
    ERROR_DO_NOT_DISTURB_MODE_ENABLED(CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED, Action.Stop),
    ERROR_STREAM_CONFIG(CameraState.ERROR_STREAM_CONFIG, Action.Stop),
    ERROR_CAMERA_IN_USE(CameraState.ERROR_CAMERA_IN_USE, Action.Wait),
    ERROR_MAX_CAMERAS_IN_USE(CameraState.ERROR_MAX_CAMERAS_IN_USE, Action.Wait),
    ERROR_OTHER_RECOVERABLE_ERROR(CameraState.ERROR_OTHER_RECOVERABLE_ERROR, Action.Recover);

    enum class Action { Stop, Wait, Recover }

    companion object {
        fun from(code: Int?): CallCameraError? = entries.firstOrNull { it.code == code }
    }
}

internal class CallCameraErrors(
    private val scope: CoroutineScope,
    private val stop: (CallCameraError) -> Unit,
) {
    private var busy: Job? = null
    private var current: CallCameraError? = null

    fun update(code: Int?) {
        val error = CallCameraError.from(code)
        current = error
        if (error?.action == CallCameraError.Action.Wait) {
            if (busy == null) busy = scope.launch {
                delay(5_000)
                current?.let(stop)
            }
            return
        }
        busy?.cancel()
        busy = null
        if (error?.action == CallCameraError.Action.Stop) stop(error)
    }
}
