package pw.komet.app.frontend.chats.chat.note

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * The seek ring round a playing note, the original's `NoteRingGeometry`, in pixels: it starts
 * at twelve o'clock and runs clockwise, just inside the circle so the knob is never cut off.
 *
 * A drag moves the knob by the angle the finger turned rather than jumping it to the finger:
 * that is what lets it pass twelve o'clock without snapping from the end back to the start.
 */
class NoteRingGeometry(private val extent: Float, private val knobRadius: Float, private val density: Float) {
    val radius: Float get() = extent / 2 - knobRadius - density
    val center: Offset get() = Offset(extent / 2, extent / 2)

    fun knobCenter(progress: Float): Offset {
        val angle = START_ANGLE + 2 * PI * progress.coerceIn(0f, 1f)
        return center + Offset((cos(angle) * radius).toFloat(), (sin(angle) * radius).toFloat())
    }

    fun angleAt(local: Offset): Float = preciseAngleAt(local).toFloat()

    /** In doubles: −π/2 as a float sits just below the start angle and reads as a full turn. */
    fun progressAt(local: Offset): Float {
        val turns = ((preciseAngleAt(local) - START_ANGLE) / (2 * PI)) % 1.0
        return (if (turns < 0) turns + 1 else turns).toFloat()
    }

    private fun preciseAngleAt(local: Offset): Double {
        val vector = local - center
        return atan2(vector.y.toDouble(), vector.x.toDouble())
    }

    fun advance(progress: Float, delta: Float): Float = (progress + delta / (2 * PI).toFloat()).coerceIn(0f, 1f)

    /** Near the knob, or on the band of the ring; everywhere else a touch is the circle's. */
    fun grabs(position: Offset, progress: Float): Boolean {
        if ((position - knobCenter(progress)).getDistance() <= KNOB_TOLERANCE * density) return true
        return kotlin.math.abs((position - center).getDistance() - radius) <= BAND_TOLERANCE * density
    }

    companion object {
        const val START_ANGLE = -PI / 2
        const val BAND_TOLERANCE = 12f
        const val KNOB_TOLERANCE = 26f
        const val STROKE = 3f
        const val KNOB = 7f
        const val KNOB_SCRUBBING = 9f

        /** The shortest turn from [from] to [to], so crossing ±π is a small step, not a lap. */
        fun angleDelta(from: Float, to: Float): Float {
            var delta = to - from
            while (delta > PI) delta -= (2 * PI).toFloat()
            while (delta < -PI) delta += (2 * PI).toFloat()
            return delta
        }
    }
}
