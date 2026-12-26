package pw.komet.app.data.media

import android.Manifest
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.opus.OggOpus
import pw.opus.OggOpusEncoder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.min

/**
 * The microphone half of a voice message: what the original gets from the `record` plugin
 * and its own `OpusOggEncoder` together. 16-bit mono PCM at 48 kHz goes into libopus as it
 * arrives instead of into a WAV converted at the end, so stopping costs one page of Ogg,
 * not a pass over the whole recording.
 *
 * Audio focus is held while the microphone is open, as the plugin holds it: a voice playing
 * in the chat, or music in another app, stops. Deviation: the plugin stops capturing for good
 * on ANY focus loss, a ducking one included, so a notification's ping cuts off the rest of the
 * voice while the screen still says it is recording. Here a real loss pauses the capture, a
 * duck is ignored, and the capture resumes when the focus comes back.
 *
 * One recorder records once. The capture runs on a thread of its own because
 * `AudioRecord.read` blocks; that thread is the only one touching the encoder until it is
 * joined, and whoever joins it — [stop] or [cancel] — is the one that closes the encoder.
 */
class VoiceRecorder(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val loudest = AtomicInteger(0)
    private var record: AudioRecord? = null
    private var encoder: OggOpusEncoder? = null
    private var capture: Thread? = null
    private var focus: AudioFocusRequest? = null

    @Volatile private var running = false
    @Volatile private var paused = false
    @Volatile private var broken = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> paused = true
            AudioManager.AUDIOFOCUS_GAIN -> paused = false
        }
    }

    /** False when the microphone could not be opened — busy, or refused; nothing is held then. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start(): Boolean {
        check(capture == null) { "a recorder records once" }
        val opened = runCatching { open() }.onFailure { Log.w(TAG, "microphone did not open", it) }
        if (opened.getOrDefault(false)) return true
        releaseAll()
        return false
    }

    /**
     * The loudest the microphone heard since the previous call, in dBFS, as the plugin
     * reports it: 0 at full scale, -160 for silence.
     */
    fun takeLevelDb(): Double {
        val peak = loudest.getAndSet(0)
        if (peak == 0) return SILENCE_DB
        return min(0.0, 20 * log10(peak / FULL_SCALE))
    }

    /** Closes the microphone and writes the recording to [target]; null when it cannot be had. */
    suspend fun stop(target: File): File? = withContext(Dispatchers.IO) {
        running = false
        capture?.join()
        abandonFocus()
        val encoder = encoder ?: return@withContext null
        try {
            if (broken) return@withContext null
            target.writeBytes(encoder.finish())
            target
        } catch (error: Exception) {
            Log.w(TAG, "recording did not encode", error)
            target.delete()
            null
        } finally {
            encoder.close()
        }
    }

    /** Closes the microphone and throws the recording away. */
    suspend fun cancel() = withContext(Dispatchers.IO) {
        running = false
        capture?.join()
        releaseAll()
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun open(): Boolean {
        val minimum = AudioRecord.getMinBufferSize(OggOpus.SAMPLE_RATE, CHANNEL, ENCODING)
        if (minimum <= 0) return false
        val opened = AudioRecord(
            MediaRecorder.AudioSource.DEFAULT,
            OggOpus.SAMPLE_RATE,
            CHANNEL,
            ENCODING,
            maxOf(minimum * 2, OggOpus.FRAME_SAMPLES * 2 * 4),
        )
        record = opened
        if (opened.state != AudioRecord.STATE_INITIALIZED) return false
        encoder = OggOpusEncoder()
        requestFocus()
        opened.startRecording()
        if (opened.recordingState != AudioRecord.RECORDSTATE_RECORDING) return false
        running = true
        capture = Thread(::captureLoop, "voice-recorder").apply { start() }
        return true
    }

    private fun captureLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val record = record ?: return
        val encoder = encoder ?: return
        val frame = ShortArray(OggOpus.FRAME_SAMPLES)
        try {
            while (running) {
                val read = record.read(frame, 0, frame.size)
                if (read < 0) {
                    broken = true
                    break
                }
                if (read == 0 || paused) continue
                encoder.write(frame, read)
                var peak = 0
                for (index in 0 until read) peak = maxOf(peak, abs(frame[index].toInt()))
                do {
                    val known = loudest.get()
                } while (peak > known && !loudest.compareAndSet(known, peak))
            }
        } catch (error: Exception) {
            Log.w(TAG, "capture stopped", error)
            broken = true
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }

    private fun requestFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(focusListener, Handler(Looper.getMainLooper()))
                .build()
            focus = request
            audio.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(focusListener, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focus?.let(audio::abandonAudioFocusRequest)
            focus = null
        } else {
            @Suppress("DEPRECATION")
            audio.abandonAudioFocus(focusListener)
        }
    }

    /** Called once the capture thread is gone, or was never started. */
    private fun releaseAll() {
        abandonFocus()
        record?.let { runCatching { it.stop() }; it.release() }
        record = null
        encoder?.close()
        encoder = null
    }

    private companion object {
        const val TAG = "VoiceRecorder"
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        const val SILENCE_DB = -160.0
        const val FULL_SCALE = 32767.0
    }
}
