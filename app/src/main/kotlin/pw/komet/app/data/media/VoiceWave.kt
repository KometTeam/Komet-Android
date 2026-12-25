package pw.komet.app.data.media

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The loudness of a recording as the original records and sends it: a level in 0..1 taken
 * every 70 ms while the microphone is open, folded into 80 bars of 0..120 for the `wave`
 * field of the AUDIO attach.
 */
object VoiceWave {
    const val BARS = 80
    const val PEAK = 120

    /** How often the level is taken; one entry of the live wave per tick. */
    const val TICK_MILLIS = 70L

    /**
     * The original's `((dBFS + 45) / 45).clamp(0, 1)`: everything quieter than -45 dBFS is
     * silence, and full scale is the top of the bar.
     */
    fun level(dbfs: Double): Float = ((dbfs + 45.0) / 45.0).coerceIn(0.0, 1.0).toFloat()

    /**
     * Each bar is the LOUDEST level of its share of the recording, not the average — a
     * short word would otherwise vanish into the pauses around it. A recording with no
     * levels is 80 zeros, which is also what the original sends then.
     */
    fun bars(levels: List<Float>): List<Int> {
        if (levels.isEmpty()) return List(BARS) { 0 }
        return List(BARS) { bar ->
            val start = floor(bar.toDouble() * levels.size / BARS).toInt()
            val end = ceil((bar + 1).toDouble() * levels.size / BARS).toInt()
                .coerceIn(start + 1, levels.size)
            val loudest = (start until end).maxOf { levels[it] }
            (loudest * PEAK).roundToInt().coerceIn(0, PEAK)
        }
    }
}
