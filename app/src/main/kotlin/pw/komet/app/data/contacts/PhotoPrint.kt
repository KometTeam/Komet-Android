package pw.komet.app.data.contacts

import kotlin.math.abs

/**
 * A coarse picture of a photo, to tell the current avatar among a gallery whose addresses and
 * missing ids say nothing: the server signs each copy of one photo under another address.
 */
class PhotoPrint private constructor(private val cells: IntArray) {
    fun sameAs(other: PhotoPrint): Boolean {
        var difference = 0L
        for (index in cells.indices) difference += abs(cells[index] - other.cells[index])
        return difference <= cells.size * MAX_MEAN_DIFFERENCE
    }

    companion object {
        const val SIDE = 12
        private const val MAX_MEAN_DIFFERENCE = 14

        /** [argb] is [width]×[height] pixels, row by row; the centre square is taken, as the avatar crops it. */
        fun of(argb: IntArray, width: Int, height: Int): PhotoPrint? {
            if (width <= 0 || height <= 0 || argb.size < width * height) return null
            val side = minOf(width, height)
            val left = (width - side) / 2
            val top = (height - side) / 2
            val sums = LongArray(SIDE * SIDE * 3)
            val counts = IntArray(SIDE * SIDE)
            for (y in 0 until side) {
                val row = y * SIDE / side
                for (x in 0 until side) {
                    val cell = row * SIDE + x * SIDE / side
                    val pixel = argb[(top + y) * width + left + x]
                    sums[cell * 3] += (pixel shr 16 and 0xFF).toLong()
                    sums[cell * 3 + 1] += (pixel shr 8 and 0xFF).toLong()
                    sums[cell * 3 + 2] += (pixel and 0xFF).toLong()
                    counts[cell]++
                }
            }
            return PhotoPrint(IntArray(sums.size) { (sums[it] / counts[it / 3].coerceAtLeast(1)).toInt() })
        }
    }
}
