package pw.komet.app.frontend.chats.chat

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Telegram's album mosaic (`MessageObject.GroupedMessages.calculate`), written anew: the pieces
 * of an album laid out by their shapes instead of in a square grid. Everything is in a space
 * [WIDTH] units wide that the bubble scales to its own width, so the result is pure and tested
 * (`AlbumMosaicTest`).
 *
 * Two to four pieces have hand-made arrangements chosen by their orientations — wide (`w`),
 * narrow (`n`) or square-ish (`q`): a narrow first piece gets a full-height column with the
 * rest stacked beside it, a wide one a full-width row above the rest. Five or more, or any piece
 * wider than 2:1, are put in two to four rows: every split with at most three pieces a row (four
 * in the middle row of a tall album) is tried, each row's height fitting its pieces exactly
 * across the width, and the split whose total height is nearest to 4:3 wins — a split that
 * puts more pieces in an upper row than in the next, or has a row lower than the smallest piece
 * should be, is charged extra. Shapes are clamped to 2:3…1.7:1 there, so nothing becomes a
 * sliver.
 */
object AlbumMosaic {
    const val WIDTH = 800f
    private const val HEIGHT = 814f

    /** Where a piece goes, in mosaic units. */
    data class Tile(val x: Float, val y: Float, val width: Float, val height: Float)

    data class Layout(val tiles: List<Tile>, val width: Float, val height: Float)

    /**
     * [ratios] are width / height (anything not positive counts as square); [unitsPerDp] is how
     * many mosaic units one dp of the screen's shorter side is, which sets the smallest piece.
     */
    fun layout(ratios: List<Float>, unitsPerDp: Float): Layout {
        val r = ratios.map { if (it > 0f && it.isFinite()) it else 1f }
        if (r.isEmpty()) return Layout(emptyList(), 0f, 0f)
        if (r.size == 1) {
            val h = min(WIDTH / r[0], HEIGHT / 2f)
            return Layout(listOf(Tile(0f, 0f, WIDTH, h)), WIDTH, h)
        }
        val minWidth = 120f * unitsPerDp
        val padding = 40f * unitsPerDp
        val minHeight = 100f * unitsPerDp
        val shapes = r.joinToString("") { if (it > 1.2f) "w" else if (it < 0.8f) "n" else "q" }
        val average = (1f + r.sum()) / r.size
        val wide = r.any { it > 2f }
        val tiles = when {
            !wide && r.size == 2 -> two(r, shapes, average, minWidth)
            !wide && r.size == 3 -> three(r, shapes, minWidth, padding, minHeight)
            !wide && r.size == 4 -> four(r, shapes, minWidth, padding, minHeight, unitsPerDp)
            else -> rows(r, average, minWidth, minHeight)
        }
        return Layout(tiles, tiles.maxOf { it.x + it.width }, tiles.maxOf { it.y + it.height })
    }

    private fun two(r: List<Float>, shapes: String, average: Float, minWidth: Float): List<Tile> {
        if (shapes == "ww" && average > 1.4f * (WIDTH / HEIGHT) && r[0] - r[1] < 0.2f) {
            val h = min(min(WIDTH / r[0], WIDTH / r[1]), HEIGHT / 2f).roundToInt().toFloat()
            return listOf(Tile(0f, 0f, WIDTH, h), Tile(0f, h, WIDTH, h))
        }
        if (shapes == "ww" || shapes == "qq") {
            val w = WIDTH / 2f
            val h = min(min(w / r[0], w / r[1]), HEIGHT).roundToInt().toFloat()
            return listOf(Tile(0f, 0f, w, h), Tile(w, 0f, w, h))
        }
        var second = max(0.4f * WIDTH, (WIDTH / r[0] / (1f / r[0] + 1f / r[1])).roundToInt().toFloat()).toInt().toFloat()
        var first = WIDTH - second
        if (first < minWidth) {
            second -= minWidth - first
            first = minWidth
        }
        val h = min(HEIGHT, min(first / r[0], second / r[1]).roundToInt().toFloat())
        return listOf(Tile(0f, 0f, first, h), Tile(first, 0f, second, h))
    }

    private fun three(r: List<Float>, shapes: String, minWidth: Float, padding: Float, minHeight: Float): List<Tile> {
        if (shapes[0] == 'n') {
            val third = min(HEIGHT * 0.5f, (r[1] * WIDTH / (r[2] + r[1])).roundToInt().toFloat())
            val second = HEIGHT - third
            val right = max(minWidth, min(WIDTH * 0.5f, min(third * r[2], second * r[1]).roundToInt().toFloat())).toInt().toFloat()
            val left = min(HEIGHT * r[0] + padding, WIDTH - right).roundToInt().toFloat()
            return listOf(Tile(0f, 0f, left, HEIGHT), Tile(left, 0f, right, second), Tile(left, second, right, third))
        }
        val first = min(WIDTH / r[0], HEIGHT * 0.66f).roundToInt().toFloat()
        val half = WIDTH / 2f
        val second = max(minHeight, min(HEIGHT - first, min(half / r[1], half / r[2]).roundToInt().toFloat()))
        return listOf(Tile(0f, 0f, WIDTH, first), Tile(0f, first, half, second), Tile(half, first, half, second))
    }

    private fun four(r: List<Float>, shapes: String, minWidth: Float, padding: Float, minHeight: Float, unitsPerDp: Float): List<Tile> {
        if (shapes[0] == 'w') {
            val top = min(WIDTH / r[0], HEIGHT * 0.66f).roundToInt().toFloat()
            var h = (WIDTH / (r[1] + r[2] + r[3])).roundToInt().toFloat()
            var w0 = max(minWidth, min(WIDTH * 0.4f, h * r[1])).toInt().toFloat()
            var w2 = max(max(minWidth, WIDTH * 0.33f), h * r[3]).toInt().toFloat()
            var w1 = WIDTH - w0 - w2
            val narrowest = 58f * unitsPerDp
            if (w1 < narrowest) {
                val diff = narrowest - w1
                w1 = narrowest
                w0 -= (diff / 2f).toInt()
                w2 -= diff - (diff / 2f).toInt()
            }
            h = max(minHeight, min(HEIGHT - top, h))
            return listOf(
                Tile(0f, 0f, WIDTH, top),
                Tile(0f, top, w0, h),
                Tile(w0, top, w1, h),
                Tile(w0 + w1, top, w2, h),
            )
        }
        val w = max(minWidth, (HEIGHT / (1f / r[1] + 1f / r[2] + 1f / r[3])).roundToInt().toFloat())
        val h0 = min(0.33f * HEIGHT, max(minHeight, w / r[1]))
        val h1 = min(0.33f * HEIGHT, max(minHeight, w / r[2]))
        val h2 = HEIGHT - h0 - h1
        val left = min(HEIGHT * r[0] + padding, WIDTH - w).roundToInt().toFloat()
        return listOf(
            Tile(0f, 0f, left, HEIGHT),
            Tile(left, 0f, w, h0),
            Tile(left, h0, w, h1),
            Tile(left, h0 + h1, w, h2),
        )
    }

    private fun rows(r: List<Float>, average: Float, minWidth: Float, minHeight: Float): List<Tile> {
        val cropped = r.map { ratio ->
            val leaning = if (average > 1.1f) max(1f, ratio) else min(1f, ratio)
            leaning.coerceIn(0.66667f, 1.7f)
        }
        val n = cropped.size
        fun height(from: Int, to: Int) = WIDTH / (from until to).sumOf { cropped[it].toDouble() }.toFloat()
        val splits = mutableListOf<List<Int>>()
        for (a in 1 until n) if (a <= 3 && n - a <= 3) splits += listOf(a, n - a)
        val middleCap = if (average < 0.85f) 4 else 3
        for (a in 1..minOf(3, n - 2)) for (b in 1..minOf(middleCap, n - a - 1)) {
            val c = n - a - b
            if (c in 1..3) splits += listOf(a, b, c)
        }
        for (a in 1..minOf(3, n - 3)) for (b in 1..minOf(3, n - a - 2)) for (c in 1..minOf(3, n - a - b - 1)) {
            val d = n - a - b - c
            if (d in 1..3) splits += listOf(a, b, c, d)
        }
        val target = WIDTH / 3f * 4f
        val best = splits.minByOrNull { split ->
            var start = 0
            val heights = split.map { count -> height(start, start + count).also { start += count } }
            var cost = abs(heights.sum() - target)
            if (split.zipWithNext().any { (upper, lower) -> upper > lower }) cost *= 1.2f
            if (heights.min() < minWidth) cost *= 1.5f
            cost
        } ?: listOf(n)
        val tiles = ArrayList<Tile>(n)
        var index = 0
        var y = 0f
        for (count in best) {
            val rowHeight = height(index, index + count)
            val drawn = max(minHeight, rowHeight)
            var x = 0f
            for (k in 0 until count) {
                val last = k == count - 1
                val w = if (last) WIDTH - x else (cropped[index] * rowHeight).toInt().toFloat()
                tiles += Tile(x, y, w, drawn)
                x += w
                index++
            }
            y += drawn
        }
        return tiles
    }
}
