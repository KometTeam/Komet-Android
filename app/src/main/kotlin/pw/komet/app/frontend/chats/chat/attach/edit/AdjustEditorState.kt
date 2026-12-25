package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import pw.komet.app.data.media.edit.BlurMask
import pw.komet.app.data.media.edit.BlurMode
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.edit.ToneCurves
import pw.komet.app.data.media.edit.withPointAt
import pw.komet.app.data.media.edit.withoutPoint
import pw.komet.app.data.media.edit.movedPoint

enum class AdjustTab { Adjust, Blur, Curves }

/**
 * What the adjust editor holds, the state of the original's `_PhotoAdjustEditorState`.
 *
 * Positions come in as dp over the picture's rectangle — the original's logical pixels — so the
 * 44 and 28 the Dart source reaches with are the same lengths here. The gesture handlers ask
 * this object, never a value a composition handed them.
 */
@Stable
internal class AdjustEditorState {
    var adjust by mutableStateOf(ColorAdjust())
    var mask by mutableStateOf(BlurMask())
        private set
    var curves by mutableStateOf(ToneCurves())
        private set
    var channel by mutableIntStateOf(ToneCurves.CHANNEL_ALL)
        private set
    var tab by mutableStateOf(AdjustTab.Adjust)
        private set

    private var blurHandle = BlurMask.HANDLE_CENTER
    private var curveDrag = NO_POINT

    /** Nothing to bake: DONE only closes, as the original's `_done` does. */
    val pristine: Boolean
        get() = adjust.pristine && !mask.enabled && curves.identity

    fun openTab(picked: AdjustTab) {
        tab = picked
    }

    fun pickBlur(mode: BlurMode) {
        mask = mask.copy(mode = mode)
    }

    fun pickChannel(picked: Int) {
        channel = picked
    }

    fun pressBlur(point: Offset, area: Size) {
        blurHandle = mask.handleAt(point.x, point.y, area.width, area.height)
    }

    fun dragBlur(point: Offset, delta: Offset, area: Size) {
        mask = mask.dragged(blurHandle, point.x, point.y, delta.x, delta.y, area.width, area.height)
    }

    /** A press near a point grabs it; anywhere else adds one there, up to ten. */
    fun pressCurve(point: Offset, area: Size) {
        if (area.width <= 0f || area.height <= 0f) return
        val curve = curves[channel]
        var hit = pointNear(point, area, curve.points.indices)
        if (hit == NO_POINT && curve.points.size < MAX_CURVE_POINTS) {
            val (added, index) = curve.withPointAt(
                x = (point.x / area.width).coerceIn(0f, 1f),
                y = (1f - point.y / area.height).coerceIn(0f, 1f),
            )
            curves = curves.with(channel, added)
            hit = index
        }
        curveDrag = hit
    }

    fun dragCurve(point: Offset, area: Size) {
        if (curveDrag == NO_POINT || area.width <= 0f || area.height <= 0f) return
        val moved = curves[channel].movedPoint(curveDrag, point.x / area.width, 1f - point.y / area.height)
        curves = curves.with(channel, moved)
    }

    fun liftCurve() {
        curveDrag = NO_POINT
    }

    /** A double tap removes an inner point; the two ends always stay. */
    fun removeCurvePoint(point: Offset, area: Size) {
        val curve = curves[channel]
        val hit = pointNear(point, area, 1 until curve.points.lastIndex)
        if (hit != NO_POINT) curves = curves.with(channel, curve.withoutPoint(hit))
    }

    private fun pointNear(point: Offset, area: Size, candidates: IntRange): Int {
        val points = curves[channel].points
        return candidates.firstOrNull { index ->
            val on = Offset(points[index].x * area.width, (1f - points[index].y) * area.height)
            (on - point).getDistance() < CURVE_REACH
        } ?: NO_POINT
    }

    private companion object {
        const val NO_POINT = -1
        const val MAX_CURVE_POINTS = 10
        const val CURVE_REACH = 28f
    }
}
