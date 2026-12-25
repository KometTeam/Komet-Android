package pw.komet.app.data.media.crop

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** What a finger grabbed on the crop frame; a port of the original's `hitCropHandle`. */
object CropHandle {
    const val NONE = -1
    const val TOP_LEFT = 0
    const val TOP_RIGHT = 1
    const val BOTTOM_RIGHT = 2
    const val BOTTOM_LEFT = 3
    const val LEFT = 4
    const val RIGHT = 5
    const val TOP = 6
    const val BOTTOM = 7
    const val INSIDE = 8

    /**
     * The original's reach, in its logical pixels: a corner wins over a side, and a side over
     * the frame itself. The caller converts it — measured in device pixels it shrinks to a
     * third on a phone, and the corners become hard to catch.
     */
    const val REACH_DP = 34f

    /** The smallest frame the original allows, in the same logical pixels. */
    const val MIN_SIZE_DP = 64f
}

fun hitCropHandle(x: Float, y: Float, crop: CropRect, reach: Float): Int {
    val corners = listOf(
        crop.left to crop.top,
        crop.right to crop.top,
        crop.right to crop.bottom,
        crop.left to crop.bottom,
    )
    corners.forEachIndexed { index, (cx, cy) ->
        if (hypot(x - cx, y - cy) < reach) return index
    }
    val insideVertically = y > crop.top - reach && y < crop.bottom + reach
    val insideHorizontally = x > crop.left - reach && x < crop.right + reach
    if (abs(x - crop.left) < reach && insideVertically) return CropHandle.LEFT
    if (abs(x - crop.right) < reach && insideVertically) return CropHandle.RIGHT
    if (abs(y - crop.top) < reach && insideHorizontally) return CropHandle.TOP
    if (abs(y - crop.bottom) < reach && insideHorizontally) return CropHandle.BOTTOM
    if (crop.contains(x, y)) return CropHandle.INSIDE
    return CropHandle.NONE
}

/**
 * The frame after a drag: an edge never leaves [bounds] and never crosses its opposite,
 * and the whole frame slides instead of growing. A port of `moveCropHandle`.
 */
fun moveCropHandle(
    crop: CropRect,
    handle: Int,
    dx: Float,
    dy: Float,
    bounds: CropRect,
    minSize: Float,
): CropRect {
    if (handle == CropHandle.INSIDE) {
        var left = crop.left + dx
        var top = crop.top + dy
        var right = crop.right + dx
        var bottom = crop.bottom + dy
        if (left < bounds.left) {
            right += bounds.left - left
            left = bounds.left
        }
        if (top < bounds.top) {
            bottom += bounds.top - top
            top = bounds.top
        }
        if (right > bounds.right) {
            left -= right - bounds.right
            right = bounds.right
        }
        if (bottom > bounds.bottom) {
            top -= bottom - bounds.bottom
            bottom = bounds.bottom
        }
        return CropRect(left, top, right, bottom)
    }

    var left = crop.left
    var top = crop.top
    var right = crop.right
    var bottom = crop.bottom
    when (handle) {
        CropHandle.TOP_LEFT -> { left += dx; top += dy }
        CropHandle.TOP_RIGHT -> { right += dx; top += dy }
        CropHandle.BOTTOM_RIGHT -> { right += dx; bottom += dy }
        CropHandle.BOTTOM_LEFT -> { left += dx; bottom += dy }
        CropHandle.LEFT -> left += dx
        CropHandle.RIGHT -> right += dx
        CropHandle.TOP -> top += dy
        CropHandle.BOTTOM -> bottom += dy
        else -> return crop
    }
    left = left.coerceIn(bounds.left, max(bounds.left, right - minSize))
    top = top.coerceIn(bounds.top, max(bounds.top, bottom - minSize))
    right = right.coerceIn(min(bounds.right, left + minSize), bounds.right)
    bottom = bottom.coerceIn(min(bounds.bottom, top + minSize), bounds.bottom)
    return CropRect(left, top, right, bottom)
}

