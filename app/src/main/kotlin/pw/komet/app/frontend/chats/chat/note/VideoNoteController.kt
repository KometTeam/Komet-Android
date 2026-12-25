package pw.komet.app.frontend.chats.chat.note

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pw.komet.app.core.coroutines.AppScope
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.note.NoteCameraResult
import pw.komet.app.data.media.note.VideoNoteRecorder
import pw.komet.app.frontend.chats.chat.ComposerRecording
import pw.komet.app.frontend.chats.chat.voice.VoiceRecordController
import pw.komet.app.frontend.widgets.Haptics

enum class VideoNoteFailure { NoAccess, NoCamera, NoMicrophone, CameraUnavailable, StartFailed, SaveFailed }

/**
 * The original's `VideoNoteController`. A tap on the mic switches the composer into note
 * mode (asking for the camera and microphone if need be); the camera opens only once a press
 * has been held for 150 ms and closes again when the press or the recording ends; the gesture is then the voice's — 110 dp left cancels, 90 dp up locks, release sends, under
 * 800 ms is a slip — and a note stops by itself at [MAX_MILLIS].
 *
 * The camera is opened, stopped and closed on [AppScope] and each step waits for the one
 * before it: the recorder's GL thread must still be alive when a stop reaches it.
 *
 * Deviation: the original opens the camera the moment note mode is chosen and keeps it open,
 * so the camera indicator lit up on a mere tap and read as recording. Leaving the app closes
 * it; the original keeps a camera the system has taken back, so its next press fails.
 */
@Stable
class VideoNoteController internal constructor(
    private val context: Context,
    private val view: View,
    private val scope: CoroutineScope,
    private val onStarted: () -> Unit,
    private val onRecorded: (PendingAttachment) -> Unit,
    private val onFailure: (VideoNoteFailure) -> Unit,
) : ComposerRecording {
    var videoMode by mutableStateOf(false)
        private set
    var cameraReady by mutableStateOf(false)
        private set
    override var isRecording by mutableStateOf(false)
        private set
    override var elapsedMs by mutableLongStateOf(0L)
        private set
    override var cancelDrag by mutableFloatStateOf(0f)
        private set
    override var locked by mutableStateOf(false)
        private set
    override var lockDrag by mutableFloatStateOf(0f)
        private set
    var flashOn by mutableStateOf(false)
        private set
    var hasFlash by mutableStateOf(false)
        private set

    /** The open camera while note mode is on; the recording layer hands it the preview. */
    var recorder by mutableStateOf<VideoNoteRecorder?>(null)
        private set

    internal var requestAccess: () -> Unit = {}

    private var front = true
    private var opening: Job? = null
    private var finishing: Job? = null
    private var closing: Job? = null
    private var starting = false
    private var switching = false
    private var cancelled = false
    private var stopRequested = false
    private var released = false
    private var yielded = false
    private var startedAt = 0L
    private var ticks: Job? = null

    fun toggleMode() {
        val toVideo = !videoMode
        videoMode = toVideo
        Haptics.tap(view)
        if (!toVideo) closeCamera()
        else if (!granted(Manifest.permission.CAMERA) || !granted(Manifest.permission.RECORD_AUDIO)) requestAccess()
    }

    /** Opens the camera ahead of a press that is turning into a long one, so recording starts sooner. */
    fun prepare() {
        if (videoMode && !isRecording && granted(Manifest.permission.CAMERA) && granted(Manifest.permission.RECORD_AUDIO)) {
            openCamera()
        }
    }

    /** Closes a camera opened by [prepare] for a press that did not record after all. */
    fun relax() {
        if (!isRecording && !starting) closeCamera()
    }

    override fun start() {
        if (isRecording || starting || released) return
        stopRequested = false
        if (recorder == null && opening == null) openCamera()
        if (recorder == null && opening == null) return
        starting = true
        AppScope.launch(Dispatchers.Main) {
            opening?.join()
            val camera = recorder
            if (camera == null || released || stopRequested) {
                stopRequested = false
                starting = false
                closeCamera()
                return@launch
            }
            val started = camera.start(PickedMediaStore.newVideoNote(context))
            starting = false
            when {
                !started -> {
                    closeCamera()
                    onFailure(VideoNoteFailure.StartFailed)
                }
                released -> finishing = AppScope.launch(Dispatchers.Main) { camera.stop()?.delete() }
                else -> begin()
            }
        }
    }

    override fun handleDrag(offsetDp: Offset) {
        if (!isRecording || locked) return
        val lock = (-offsetDp.y / VoiceRecordController.LOCK_THRESHOLD).coerceIn(0f, 1f)
        lockDrag = lock
        if (lock >= 1f) {
            locked = true
            lockDrag = 0f
            cancelDrag = 0f
            Haptics.send(view)
            return
        }
        val drag = (-offsetDp.x / VoiceRecordController.CANCEL_THRESHOLD).coerceIn(0f, 1f)
        cancelDrag = drag
        if (drag >= 1f && !cancelled) {
            cancelled = true
            scope.launch { Haptics.error(view) }
            stop(cancel = true)
        }
    }

    override fun handleEnd() {
        if (!locked) stop(cancel = false)
    }

    override fun stop(cancel: Boolean) {
        val camera = recorder
        if (!isRecording || camera == null) {
            stopRequested = true
            return
        }
        ticks?.cancel()
        ticks = null
        val elapsed = (SystemClock.elapsedRealtime() - startedAt).coerceAtMost(MAX_MILLIS)
        isRecording = false
        cancelDrag = 0f
        lockDrag = 0f
        locked = false
        if (flashOn) {
            flashOn = false
            camera.setTorch(false)
        }
        val discard = cancel || cancelled || elapsed < VoiceRecordController.MIN_MILLIS
        finishing = AppScope.launch(Dispatchers.Main) {
            val file = camera.stop()
            when {
                file == null -> if (!discard) onFailure(VideoNoteFailure.SaveFailed)
                discard -> file.delete()
                else -> onRecorded(PickedMediaStore.stageVideoNote(context, file, elapsed))
            }
        }
        closeCamera()
    }

    fun flipCamera() {
        val camera = recorder ?: return
        if (!cameraReady || switching) return
        switching = true
        AppScope.launch(Dispatchers.Main) {
            if (camera.switchCamera()) {
                front = camera.frontFacing
                Haptics.tap(view)
            }
            hasFlash = camera.hasFlash
            if (!hasFlash) flashOn = false
            switching = false
        }
    }

    fun toggleFlash() {
        val camera = recorder ?: return
        flashOn = camera.setTorch(!flashOn)
        Haptics.tap(view)
    }

    /** The answer of the permission dialog raised by [openCamera]. */
    internal fun onAccess(camera: Boolean, microphone: Boolean) {
        if (camera && microphone) return
        videoMode = false
        onFailure(
            when {
                !camera && !microphone -> VideoNoteFailure.NoAccess
                camera -> VideoNoteFailure.NoMicrophone
                else -> VideoNoteFailure.NoCamera
            },
        )
    }

    internal fun onBackground() {
        if (isRecording) stop(cancel = true)
        closeCamera()
    }

    /**
     * The attachment sheet's live tile wants a camera too, and most phones keep one open at a
     * time — the one opened last wins. So the note camera steps aside while the sheet is up
     * instead of reading the loss as a failure and leaving note mode; the next press opens it again.
     */
    internal fun yieldCamera(yielding: Boolean) {
        yielded = yielding
        if (yielding) onBackground()
    }

    internal fun release() {
        released = true
        onBackground()
    }

    private fun openCamera() {
        if (recorder != null || opening != null || released || yielded) return
        if (!granted(Manifest.permission.CAMERA) || !granted(Manifest.permission.RECORD_AUDIO)) {
            requestAccess()
            return
        }
        val camera = VideoNoteRecorder(context)
        val pending = listOfNotNull(finishing, closing)
        opening = AppScope.launch(Dispatchers.Main) {
            pending.forEach { it.join() }
            val result = camera.open(front)
            opening = null
            if (released || yielded || !videoMode || result != NoteCameraResult.Opened) {
                camera.close()
                if (result != NoteCameraResult.Opened && !released && !yielded && videoMode) {
                    videoMode = false
                    onFailure(VideoNoteFailure.CameraUnavailable)
                }
                return@launch
            }
            camera.onLost = ::onCameraLost
            recorder = camera
            hasFlash = camera.hasFlash
            cameraReady = true
            view.keepScreenOn = true
        }
    }

    private fun closeCamera() {
        val camera = recorder ?: return
        recorder = null
        cameraReady = false
        hasFlash = false
        flashOn = false
        view.keepScreenOn = false
        val pending = finishing
        closing = AppScope.launch(Dispatchers.Main) {
            pending?.join()
            camera.close()
        }
    }

    private fun onCameraLost() {
        if (isRecording) stop(cancel = true)
        closeCamera()
        if (videoMode && !released && !yielded) {
            videoMode = false
            onFailure(VideoNoteFailure.CameraUnavailable)
        }
    }

    private fun begin() {
        cancelled = false
        startedAt = SystemClock.elapsedRealtime()
        elapsedMs = 0L
        cancelDrag = 0f
        lockDrag = 0f
        locked = false
        isRecording = true
        onStarted()
        Haptics.send(view)
        ticks = scope.launch {
            while (isActive) {
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                elapsedMs = elapsed.coerceAtMost(MAX_MILLIS)
                if (elapsed >= MAX_MILLIS) {
                    stop(cancel = false)
                    break
                }
                delay(CLOCK_TICK_MILLIS)
            }
        }
        if (stopRequested) {
            stopRequested = false
            stop(cancel = false)
        }
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val MAX_MILLIS = 60_000L
        private const val CLOCK_TICK_MILLIS = 50L
    }
}

@Composable
fun rememberVideoNoteController(
    onRecorded: (PendingAttachment) -> Unit,
    onFailure: (VideoNoteFailure) -> Unit,
): VideoNoteController {
    val context = LocalContext.current
    val view = LocalView.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val currentOnRecorded by rememberUpdatedState(onRecorded)
    val currentOnFailure by rememberUpdatedState(onFailure)
    val controller = remember {
        VideoNoteController(
            context = context,
            view = view,
            scope = scope,
            onStarted = { focus.clearFocus() },
            onRecorded = { currentOnRecorded(it) },
            onFailure = { currentOnFailure(it) },
        )
    }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answer ->
        controller.onAccess(
            camera = answer[Manifest.permission.CAMERA] ?: granted(context, Manifest.permission.CAMERA),
            microphone = answer[Manifest.permission.RECORD_AUDIO] ?: granted(context, Manifest.permission.RECORD_AUDIO),
        )
    }
    SideEffect {
        controller.requestAccess = {
            access.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { controller.onBackground() }
    DisposableEffect(controller) { onDispose { controller.release() } }
    return controller
}

private fun granted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
