package pw.komet.app.frontend.chats.chat.voice

import android.Manifest
import android.annotation.SuppressLint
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
import androidx.compose.runtime.mutableStateListOf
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
import kotlinx.coroutines.withContext
import pw.komet.app.core.coroutines.AppScope
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.VoiceRecorder
import pw.komet.app.data.media.VoiceWave
import pw.komet.app.frontend.chats.chat.ComposerRecording
import pw.komet.app.frontend.widgets.Haptics
import java.io.File

enum class VoiceRecordFailure { NoMicrophone, StartFailed, EncodeFailed }

/**
 * The hold-to-record gesture of the original's `VoiceRecordController`. A long press on the
 * mic opens the microphone; sliding [CANCEL_THRESHOLD] dp to the left throws the recording
 * away, sliding [LOCK_THRESHOLD] dp up locks it so the finger can let go, and letting go
 * sends it. Anything shorter than [MIN_MILLIS] is taken for a slip and dropped.
 *
 * The microphone is opened, closed and encoded on [AppScope], never on the screen's scope:
 * a screen that went away while the microphone was opening would otherwise leave it open
 * with nobody left to close it. The clock and the level ticks belong to the screen.
 */
@Stable
class VoiceRecordController internal constructor(
    private val context: Context,
    private val view: View,
    private val scope: CoroutineScope,
    private val onStarted: () -> Unit,
    private val onRecorded: (File, Long, List<Float>) -> Unit,
    private val onFailure: (VoiceRecordFailure) -> Unit,
) : ComposerRecording {
    override var isRecording by mutableStateOf(false)
        private set
    override var elapsedMs by mutableLongStateOf(0L)
        private set
    override var cancelDrag by mutableFloatStateOf(0f)
        private set

    /** The latest level, 0..1: the dot and the glow around the button follow it. */
    var amplitude by mutableFloatStateOf(0f)
        private set
    override var locked by mutableStateOf(false)
        private set
    override var lockDrag by mutableFloatStateOf(0f)
        private set

    /** One level per tick since the start; the live wave draws the newest of them. */
    val levels = mutableStateListOf<Float>()

    internal var requestPermission: () -> Unit = {}

    private var recorder: VoiceRecorder? = null
    private var opening = false
    private var cancelled = false
    private var stopRequested = false
    private var released = false
    private var startedAt = 0L
    private var ticks: Job? = null

    /**
     * Without the permission this only asks for it: the dialog takes the finger away, so the
     * press that raised it records nothing — the original's `hasPermission()` behaves alike.
     */
    @SuppressLint("MissingPermission")
    override fun start() {
        if (isRecording || opening || released) return
        stopRequested = false
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermission()
            return
        }
        val recorder = VoiceRecorder(context)
        opening = true
        AppScope.launch(Dispatchers.Main) {
            val opened = withContext(Dispatchers.IO) { recorder.start() }
            opening = false
            when {
                released -> if (opened) recorder.cancel()
                !opened -> onFailure(VoiceRecordFailure.StartFailed)
                else -> begin(recorder)
            }
        }
    }

    override fun handleDrag(offsetDp: Offset) {
        if (!isRecording || locked) return
        val lock = (-offsetDp.y / LOCK_THRESHOLD).coerceIn(0f, 1f)
        lockDrag = lock
        if (lock >= 1f) {
            locked = true
            lockDrag = 0f
            cancelDrag = 0f
            Haptics.send(view)
            return
        }
        val drag = (-offsetDp.x / CANCEL_THRESHOLD).coerceIn(0f, 1f)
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

    /** A stop that arrives while the microphone is still opening is carried out right after. */
    override fun stop(cancel: Boolean) {
        val recorder = recorder
        if (!isRecording || recorder == null) {
            stopRequested = true
            return
        }
        this.recorder = null
        ticks?.cancel()
        ticks = null
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        isRecording = false
        view.keepScreenOn = false
        cancelDrag = 0f
        amplitude = 0f
        locked = false
        lockDrag = 0f
        val recorded = levels.toList()
        levels.clear()
        val discard = cancel || cancelled || elapsed < MIN_MILLIS
        AppScope.launch(Dispatchers.Main) {
            if (discard) {
                recorder.cancel()
                return@launch
            }
            val file = recorder.stop(PickedMediaStore.newRecording(context))
            if (file == null) onFailure(VoiceRecordFailure.EncodeFailed) else onRecorded(file, elapsed, recorded)
        }
    }

    /** The screen is going away; a recording still running is thrown away, as in the original. */
    internal fun release() {
        released = true
        if (isRecording) stop(cancel = true)
    }

    private fun begin(recorder: VoiceRecorder) {
        this.recorder = recorder
        cancelled = false
        levels.clear()
        startedAt = SystemClock.elapsedRealtime()
        elapsedMs = 0L
        cancelDrag = 0f
        amplitude = 0f
        locked = false
        lockDrag = 0f
        isRecording = true
        view.keepScreenOn = true
        onStarted()
        Haptics.send(view)
        ticks = scope.launch {
            launch {
                while (isActive) {
                    elapsedMs = SystemClock.elapsedRealtime() - startedAt
                    delay(CLOCK_TICK_MILLIS)
                }
            }
            while (isActive) {
                delay(VoiceWave.TICK_MILLIS)
                val level = VoiceWave.level(recorder.takeLevelDb())
                levels += level
                amplitude = level
            }
        }
        if (stopRequested) {
            stopRequested = false
            stop(cancel = false)
        }
    }

    companion object {
        const val MIN_MILLIS = 800L
        const val CANCEL_THRESHOLD = 110f
        const val LOCK_THRESHOLD = 90f
        private const val CLOCK_TICK_MILLIS = 100L
    }
}

/**
 * The controller for one chat screen. Leaving the app throws a running recording away, as
 * the original does on `paused`/`hidden`: the microphone is not kept open behind the user's
 * back, and a recording nobody is holding cannot be sent by letting go.
 */
@Composable
fun rememberVoiceRecordController(
    onRecorded: (File, Long, List<Float>) -> Unit,
    onFailure: (VoiceRecordFailure) -> Unit,
): VoiceRecordController {
    val context = LocalContext.current
    val view = LocalView.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val currentOnRecorded by rememberUpdatedState(onRecorded)
    val currentOnFailure by rememberUpdatedState(onFailure)
    val controller = remember {
        VoiceRecordController(
            context = context,
            view = view,
            scope = scope,
            onStarted = { focus.clearFocus() },
            onRecorded = { file, duration, levels -> currentOnRecorded(file, duration, levels) },
            onFailure = { currentOnFailure(it) },
        )
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) currentOnFailure(VoiceRecordFailure.NoMicrophone)
    }
    SideEffect { controller.requestPermission = { permission.launch(Manifest.permission.RECORD_AUDIO) } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (controller.isRecording) controller.stop(cancel = true)
    }
    DisposableEffect(controller) { onDispose { controller.release() } }
    return controller
}
