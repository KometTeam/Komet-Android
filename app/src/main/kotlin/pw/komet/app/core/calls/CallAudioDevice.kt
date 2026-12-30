package pw.komet.app.core.calls

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.telecom.CallControlScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import pw.komet.app.core.coroutines.LoggedFailures
import kotlin.math.sqrt

enum class AudioRoute { Earpiece, Speaker, Bluetooth, Headset }

/**
 * The microphone and the loudspeaker of a call: 48 kHz mono 16-bit both ways, as the SDK
 * takes and gives it, the platform's echo canceller and noise suppressor on the microphone.
 * [peerLevel] is how loud the other side is now, 0..1, for the screen to breathe with.
 */
class AndroidCallMedia(context: Context) : CallMedia {
    private val app = context.applicationContext
    private var scope: CoroutineScope? = null
    override var stopping: Job? = null
        private set
    private val _peerLevel = MutableStateFlow(0f)
    val peerLevel: StateFlow<Float> = _peerLevel.asStateFlow()
    private val speech = SelfSpeechDetector()
    private var speechJob: Job? = null
    private val _selfTalking = MutableStateFlow(false)
    internal val selfTalking = _selfTalking.asStateFlow()

    @Synchronized
    @SuppressLint("MissingPermission")
    override fun start(stream: CallStream) {
        stop()
        val running = CoroutineScope(SupervisorJob() + Dispatchers.IO + LoggedFailures)
        scope = running
        running.launch { play(stream) }
        running.launch { record(stream, running) }
    }

    @Synchronized
    override fun monitorSelfSpeech(enabled: Boolean) {
        speechJob?.cancel()
        speechJob = null
        speech.reset()
        _selfTalking.value = false
        if (!enabled) return
        speechJob = scope?.launch {
            while (isActive) {
                delay(200)
                synchronized(this@AndroidCallMedia) {
                    if (!isActive) return@launch
                    _selfTalking.value = speech.check(SystemClock.elapsedRealtime())
                }
            }
        }
    }

    @Synchronized
    override fun stop() {
        monitorSelfSpeech(false)
        stopping = scope?.coroutineContext?.get(Job) ?: stopping
        scope?.cancel()
        scope = null
        _peerLevel.value = 0f
    }

    private suspend fun play(stream: CallStream) {
        val minimum = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minimum, BLOCK * 2 * 8))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        try {
            track.play()
            var smoothed = 0f
            stream.audio.collect { samples ->
                track.write(samples, 0, samples.size)
                smoothed = smoothed * 0.6f + level(samples) * 0.4f
                _peerLevel.value = smoothed
            }
        } finally {
            runCatching { track.stop() }
            track.release()
            _peerLevel.value = 0f
        }
    }

    @SuppressLint("MissingPermission")
    private fun record(stream: CallStream, running: CoroutineScope) {
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimum, BLOCK * 2 * 4),
            )
        }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: return
        val echo = if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(recorder.audioSessionId) else null
        val noise = if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(recorder.audioSessionId) else null
        echo?.enabled = true
        noise?.enabled = true
        val block = ShortArray(BLOCK)
        try {
            recorder.startRecording()
            while (running.isActive) {
                val read = recorder.read(block, 0, block.size)
                if (read <= 0) continue
                synchronized(this) {
                    if (speechJob != null && scope === running) speech.capture(block, read)
                }
                val ok = runCatching { stream.write(if (read == block.size) block else block.copyOf(read)) }
                if (ok.isFailure) break
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            echo?.release()
            noise?.release()
        }
    }

    private fun level(samples: ShortArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        for (s in samples) sum += s.toDouble() * s
        val rms = sqrt(sum / samples.size) / Short.MAX_VALUE
        return (rms * 4).toFloat().coerceIn(0f, 1f)
    }

    private companion object {
        const val RATE = 48_000
        const val BLOCK = 480
    }
}

/**
 * Where a call is heard: the earpiece, the loudspeaker, a wired headset or Bluetooth. Holds the
 * communication mode and audio focus while engaged; from Android 12 through
 * `setCommunicationDevice`, below through the speakerphone switch and SCO.
 */
class CallAudioRouter(context: Context) {
    private val audio = context.applicationContext.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val _route = MutableStateFlow(AudioRoute.Earpiece)
    val route: StateFlow<AudioRoute> = _route.asStateFlow()
    private val _available = MutableStateFlow(listOf(AudioRoute.Earpiece, AudioRoute.Speaker))
    val available: StateFlow<List<AudioRoute>> = _available.asStateFlow()
    private var focus: Any? = null
    private var engaged = false
    private var chosen = false
    private var video = false
    private var telecom: TelecomRoutes? = null

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh(pick = true)

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh(pick = true)
    }

    @RequiresApi(26)
    internal suspend fun followTelecom(scope: CallControlScope, speaker: Boolean, enabled: Flow<Boolean>) = coroutineScope {
        val session = TelecomRoutes(speaker, coroutineContext.job)
        synchronized(this@CallAudioRouter) {
            ensureActive()
            if (engaged) return@coroutineScope
            telecom?.job?.cancel()
            telecom = session
        }
        try {
            session.follow(scope, enabled) { current, routes ->
                synchronized(this@CallAudioRouter) {
                    if (telecom === session) {
                        _available.value = routes
                        if (current != null) _route.value = current
                    }
                }
            }
        } finally {
            synchronized(this@CallAudioRouter) {
                if (telecom === session) {
                    telecom = null
                    _route.value = AudioRoute.Earpiece
                    _available.value = listOf(AudioRoute.Earpiece, AudioRoute.Speaker)
                }
            }
        }
    }

    @Synchronized
    fun engage(speaker: Boolean, interrupted: () -> Unit): Boolean {
        if (engaged) release()
        if (audio.mode == AudioManager.MODE_IN_CALL) return false
        telecom?.job?.cancel()
        telecom = null
        val listener = AudioManager.OnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                interrupted()
            }
        }
        val result = if (Build.VERSION.SDK_INT >= 26) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setOnAudioFocusChangeListener(listener, main)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .build()
            focus = request
            audio.requestAudioFocus(request)
        } else {
            focus = listener
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(listener, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
        if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            focus = null
            return false
        }
        engaged = true
        chosen = false
        video = speaker
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        audio.registerAudioDeviceCallback(devices, main)
        refresh(pick = false)
        select(preferred(speaker), byUser = false)
        return true
    }

    @Synchronized
    fun release() {
        if (!engaged) return
        engaged = false
        audio.unregisterAudioDeviceCallback(devices)
        if (Build.VERSION.SDK_INT >= 31) {
            audio.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = false
            @Suppress("DEPRECATION")
            if (audio.isBluetoothScoOn) audio.stopBluetoothSco()
        }
        if (Build.VERSION.SDK_INT >= 26) {
            (focus as? AudioFocusRequest)?.let(audio::abandonAudioFocusRequest)
        } else {
            @Suppress("DEPRECATION")
            audio.abandonAudioFocus(focus as? AudioManager.OnAudioFocusChangeListener)
        }
        focus = null
        if (audio.mode == AudioManager.MODE_IN_COMMUNICATION) audio.mode = AudioManager.MODE_NORMAL
        _route.value = AudioRoute.Earpiece
    }

    @Synchronized
    fun select(route: AudioRoute, byUser: Boolean = true) {
        telecom?.let { return it.select(route, byUser) }
        if (!engaged) return
        if (byUser) chosen = true
        if (Build.VERSION.SDK_INT >= 31) {
            val device = audio.availableCommunicationDevices.firstOrNull { routeOf(it.type) == route }
            if (device != null && audio.setCommunicationDevice(device)) _route.value = route
        } else {
            @Suppress("DEPRECATION")
            when (route) {
                AudioRoute.Speaker -> {
                    if (audio.isBluetoothScoOn) audio.stopBluetoothSco()
                    audio.isSpeakerphoneOn = true
                }
                AudioRoute.Bluetooth -> {
                    audio.isSpeakerphoneOn = false
                    audio.startBluetoothSco()
                    audio.isBluetoothScoOn = true
                }
                else -> {
                    if (audio.isBluetoothScoOn) audio.stopBluetoothSco()
                    audio.isSpeakerphoneOn = false
                }
            }
            _route.value = route
        }
    }

    @Synchronized
    fun videoChanged(enabled: Boolean) {
        telecom?.let { return it.videoChanged(enabled) }
        if (!engaged) return
        video = enabled
        if (enabled && route.value == AudioRoute.Earpiece) chosen = false
        if (!chosen) select(preferred(enabled), byUser = false)
    }

    @Synchronized
    private fun refresh(pick: Boolean) {
        if (!engaged) return
        val found = if (Build.VERSION.SDK_INT >= 31) {
            audio.availableCommunicationDevices.mapNotNull { routeOf(it.type) }
        } else {
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { routeOf(it.type) } + AudioRoute.Earpiece
        }
        val routes = AudioRoute.entries.filter { it in found || it == AudioRoute.Speaker }
            .let { list -> if (AudioRoute.Headset in list) list - AudioRoute.Earpiece else list }
        _available.value = routes
        if (!pick) return
        if (_route.value !in routes || !chosen) select(preferred(video || _route.value == AudioRoute.Speaker), byUser = false)
    }

    private fun preferred(speaker: Boolean): AudioRoute {
        val routes = _available.value
        return when {
            AudioRoute.Bluetooth in routes -> AudioRoute.Bluetooth
            AudioRoute.Headset in routes -> AudioRoute.Headset
            speaker -> AudioRoute.Speaker
            else -> AudioRoute.Earpiece
        }
    }

    private fun routeOf(type: Int): AudioRoute? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRoute.Earpiece
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.Speaker
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET ->
            AudioRoute.Headset
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioRoute.Bluetooth
        else -> if (Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET) AudioRoute.Bluetooth else null
    }
}
