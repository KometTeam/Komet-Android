package pw.komet.app.data.media.edit

/**
 * The curves tab of the adjust editor: four polylines over the unit square — one master and
 * one per channel — turned into lookup tables.
 *
 * The master runs AFTER the channel, as in the original (`m[r[i]]`), and a table is what both
 * the live preview over the small copy and the bake over the full picture apply, so what is
 * seen and what is written come from the same numbers.
 */
data class CurvePoint(val x: Float, val y: Float)

data class ToneCurve(val points: List<CurvePoint> = Identity) {
    val identity: Boolean
        get() = points.size == 2 && points.first() == Identity[0] && points.last() == Identity[1]

    fun valueAt(x: Float): Float {
        if (x <= points.first().x) return points.first().y
        if (x >= points.last().x) return points.last().y
        for (index in 0 until points.size - 1) {
            val a = points[index]
            val b = points[index + 1]
            if (x >= a.x && x <= b.x) {
                val span = b.x - a.x
                val t = if (span < 1e-6f) 0f else (x - a.x) / span
                return a.y + (b.y - a.y) * t
            }
        }
        return points.last().y
    }

    fun lut(): IntArray = IntArray(256) { i ->
        Math.round(valueAt(i / 255f) * 255f).coerceIn(0, 255)
    }

    companion object {
        val Identity = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
    }
}

/** The four curves as the editor holds them: master, red, green, blue. */
data class ToneCurves(
    val master: ToneCurve = ToneCurve(),
    val red: ToneCurve = ToneCurve(),
    val green: ToneCurve = ToneCurve(),
    val blue: ToneCurve = ToneCurve(),
) {
    val identity: Boolean
        get() = master.identity && red.identity && green.identity && blue.identity

    operator fun get(channel: Int): ToneCurve = when (channel) {
        CHANNEL_RED -> red
        CHANNEL_GREEN -> green
        CHANNEL_BLUE -> blue
        else -> master
    }

    fun with(channel: Int, curve: ToneCurve): ToneCurves = when (channel) {
        CHANNEL_RED -> copy(red = curve)
        CHANNEL_GREEN -> copy(green = curve)
        CHANNEL_BLUE -> copy(blue = curve)
        else -> copy(master = curve)
    }

    fun tables(): ChannelLuts {
        val m = master.lut()
        fun combined(curve: ToneCurve): IntArray {
            val channel = curve.lut()
            return IntArray(256) { m[channel[it]] }
        }
        return ChannelLuts(combined(red), combined(green), combined(blue))
    }

    companion object {
        const val CHANNEL_ALL = 0
        const val CHANNEL_RED = 1
        const val CHANNEL_GREEN = 2
        const val CHANNEL_BLUE = 3
    }
}

data class ChannelLuts(val red: IntArray, val green: IntArray, val blue: IntArray) {
    /** Applies the tables to ARGB pixels in place; alpha is left alone, as the original leaves it. */
    fun applyTo(pixels: IntArray, from: Int = 0, count: Int = pixels.size) {
        for (index in from until from + count) {
            val pixel = pixels[index]
            pixels[index] = (pixel and ALPHA_MASK) or
                (red[(pixel shr 16) and 0xFF] shl 16) or
                (green[(pixel shr 8) and 0xFF] shl 8) or
                blue[pixel and 0xFF]
        }
    }

    override fun equals(other: Any?): Boolean =
        other is ChannelLuts &&
            red.contentEquals(other.red) &&
            green.contentEquals(other.green) &&
            blue.contentEquals(other.blue)

    override fun hashCode(): Int =
        (red.contentHashCode() * 31 + green.contentHashCode()) * 31 + blue.contentHashCode()
}

/**
 * Where a curve point goes when it is dragged: the ends keep their x, an inner one stays
 * between its neighbours, and y is free — the original's `_onCurvePanUpdate`.
 */
fun ToneCurve.movedPoint(index: Int, x: Float, y: Float): ToneCurve {
    if (index !in points.indices) return this
    val clampedY = y.coerceIn(0f, 1f)
    val clampedX = when (index) {
        0 -> 0f
        points.lastIndex -> 1f
        else -> {
            val low = points[index - 1].x + 0.01f
            val high = points[index + 1].x - 0.01f
            x.coerceIn(low, maxOf(low, high))
        }
    }
    return ToneCurve(points.toMutableList().also { it[index] = CurvePoint(clampedX, clampedY) })
}

fun ToneCurve.withPointAt(x: Float, y: Float): Pair<ToneCurve, Int> {
    val insert = points.indexOfFirst { it.x > x }.takeIf { it >= 0 } ?: points.size
    val updated = points.toMutableList().also { it.add(insert, CurvePoint(x, y)) }
    return ToneCurve(updated) to insert
}

fun ToneCurve.withoutPoint(index: Int): ToneCurve {
    if (index <= 0 || index >= points.lastIndex) return this
    return ToneCurve(points.toMutableList().also { it.removeAt(index) })
}

private const val ALPHA_MASK = 0xFF shl 24
