package pw.komet.app.core.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * The sounds of a call: the device's ringtone and vibration for an incoming one (as the ringer
 * mode allows), the ringback while the other side's phone rings, a busy tone when it is busy.
 */
class CallRinger(context: Context) {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var vibrating = false
    private var tone: ToneGenerator? = null

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        app.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        app.getSystemService(Vibrator::class.java)
    }

    fun ring() {
        if (ringtone != null || vibrating) return
        val mode = audio.ringerMode
        if (mode == AudioManager.RINGER_MODE_NORMAL) {
            ringtone = runCatching {
                RingtoneManager.getRingtone(app, RingtoneManager.getActualDefaultRingtoneUri(app, RingtoneManager.TYPE_RINGTONE))
            }.getOrNull()?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                play()
            }
        }
        if (mode != AudioManager.RINGER_MODE_SILENT) vibrate()
    }

    fun ringback(on: Boolean) {
        if (!on) return stopTone()
        if (tone != null) return
        tone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, TONE_VOLUME) }.getOrNull()
            ?.also { it.startTone(ToneGenerator.TONE_SUP_RINGTONE) }
    }

    fun busy() {
        stopTone()
        val generator = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, TONE_VOLUME) }.getOrNull() ?: return
        generator.startTone(ToneGenerator.TONE_SUP_BUSY, BUSY_MILLIS)
        main.postDelayed({ generator.release() }, BUSY_MILLIS + 200L)
    }

    fun stop() {
        ringtone?.stop()
        ringtone = null
        if (vibrating) vibrator?.cancel()
        vibrating = false
        stopTone()
    }

    private fun stopTone() {
        tone?.stopTone()
        tone?.release()
        tone = null
    }

    private fun vibrate() {
        val vibrator = vibrator?.takeIf { it.hasVibrator() } ?: return
        vibrating = true
        val pattern = longArrayOf(0, 700, 900)
        if (Build.VERSION.SDK_INT >= 26) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, 1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, 1)
        }
    }

    private companion object {
        const val TONE_VOLUME = 80
        const val BUSY_MILLIS = 1_500
    }
}
