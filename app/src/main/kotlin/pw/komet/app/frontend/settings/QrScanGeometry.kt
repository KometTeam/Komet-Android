package pw.komet.app.frontend.settings

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Where the scanner's frame stands, the original's `_TelegramStyleFinderOverlay` maths: a square of
 * 68 % of the shorter side a little above the middle while nothing is seen, else a square round the
 * code. Pure, so the mapping from the camera's frame to the screen is tested.
 */
internal object QrScanGeometry {
    const val SNAP_PX = 14f

    fun defaultFinder(layout: Size): Rect {
        val side = min(layout.width, layout.height) * 0.68f
        val left = (layout.width - side) / 2f
        val top = (layout.height - side) / 2f - layout.height * 0.06f
        return Rect(left, top, left + side, top + side)
    }

    /**
     * A point of the analysed image ([imageWidth]×[imageHeight] as the sensor gave it, turned by
     * [rotationDegrees] to stand upright) on a [layout] the picture covers centred, as the
     * viewfinder's crop does; [mirrored] for a front camera.
     */
    fun toLayout(
        point: Offset,
        imageWidth: Int,
        imageHeight: Int,
        rotationDegrees: Int,
        layout: Size,
        mirrored: Boolean = false,
    ): Offset {
        val w = imageWidth.toFloat()
        val h = imageHeight.toFloat()
        val (upright, uprightSize) = when (((rotationDegrees % 360) + 360) % 360) {
            90 -> Offset(h - point.y, point.x) to Size(h, w)
            180 -> Offset(w - point.x, h - point.y) to Size(w, h)
            270 -> Offset(point.y, w - point.x) to Size(h, w)
            else -> point to Size(w, h)
        }
        val seen = if (mirrored) Offset(uprightSize.width - upright.x, upright.y) else upright
        val ratio = max(layout.width / uprightSize.width, layout.height / uprightSize.height)
        val hPad = (uprightSize.width * ratio - layout.width) / 2f
        val vPad = (uprightSize.height * ratio - layout.height) / 2f
        return Offset(seen.x * ratio - hPad, seen.y * ratio - vPad)
    }

    /**
     * The square round a code whose finder patterns' centres are [points]: those centres lie three
     * and a half modules in from the code's edges, about [FINDER_INSET] of the span between them for
     * the sizes a sign-in shows, so the span is widened by that before [padding] is added.
     */
    fun finderAround(points: List<Offset>, layout: Size, padding: Float): Rect? {
        if (points.size < 3) return null
        val minX = points.minOf { it.x }
        val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        val span = max(maxX - minX, maxY - minY)
        if (span <= 0f) return null
        val side = span * (1f + 2f * FINDER_INSET) + 2f * padding
        val center = Offset((minX + maxX) / 2f, (minY + maxY) / 2f)
        val square = Rect(center.x - side / 2f, center.y - side / 2f, center.x + side / 2f, center.y + side / 2f)
        val clipped = square.intersect(Rect(0f, 0f, layout.width, layout.height))
        if (clipped.width <= 0f || clipped.height <= 0f) return null
        return clipped
    }

    fun close(a: Rect, b: Rect): Boolean =
        abs(a.left - b.left) < SNAP_PX && abs(a.top - b.top) < SNAP_PX &&
            abs(a.width - b.width) < SNAP_PX && abs(a.height - b.height) < SNAP_PX

    /** The original's corner: 16 dp at most, never more than 14 % of the frame. */
    fun cornerRadius(rect: Rect, maxRadius: Float): Float = min(maxRadius, min(rect.width, rect.height) * 0.14f)

    private const val FINDER_INSET = 0.15f
}
