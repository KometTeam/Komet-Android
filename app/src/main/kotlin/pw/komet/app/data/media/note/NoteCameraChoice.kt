package pw.komet.app.data.media.note

import kotlin.math.abs

data class CameraSize(val width: Int, val height: Int)

data class FpsRange(val lower: Int, val upper: Int)

/**
 * What the camera is asked for, as the original's `VideoNoteRecorder` picks it: the frame the
 * square is cut from, and the auto-exposure range that holds the frame rate.
 */
object NoteCameraChoice {
    /**
     * The short side must hold the whole square; among those, the size nearest to 16:9 with a
     * short side of 720 — 1080 for a 1080 note — so the crop keeps detail without the camera
     * streaming a sensor-sized frame at 30 fps.
     */
    fun outputSize(sizes: List<CameraSize>, edge: Int): CameraSize {
        val targetShort = maxOf(720, edge)
        val targetLong = targetShort * 16 / 9
        val fallback = CameraSize(targetLong, targetShort)
        var best = sizes.firstOrNull() ?: return fallback
        var bestScore = Int.MAX_VALUE
        sizes.forEach { size ->
            val long = maxOf(size.width, size.height)
            val short = minOf(size.width, size.height)
            if (short < edge) return@forEach
            val score = abs(long - targetLong) + abs(short - targetShort)
            if (score < bestScore) {
                bestScore = score
                best = size
            }
        }
        return best
    }

    /**
     * A fixed [fps, fps] range when there is one, else the narrowest range holding [fps], and
     * when none holds it, the fastest the camera has.
     */
    fun fpsRange(ranges: List<FpsRange>, fps: Int): FpsRange? {
        if (ranges.isEmpty()) return null
        val covering = ranges.filter { it.lower <= fps && fps <= it.upper }
        if (covering.isNotEmpty()) {
            return covering.minBy { (it.upper - it.lower) * 1000 + (fps - it.lower) }
        }
        return ranges.maxBy { it.upper * 1000 - (it.upper - it.lower) }
    }

    /**
     * The encoder's bit rate: the official client's 1 Mbit/s for 480×480 at 30 fps, scaled by
     * the area of the frame and the frame rate.
     */
    fun bitrate(edge: Int, fps: Int): Int = (1_024_000L * edge * edge / (480L * 480L) * fps / 30L).toInt()
}
