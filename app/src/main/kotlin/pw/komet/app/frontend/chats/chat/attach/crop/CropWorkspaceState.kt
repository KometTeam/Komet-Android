package pw.komet.app.frontend.chats.chat.attach.crop

import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pw.komet.app.data.media.crop.CropGeometry
import pw.komet.app.data.media.crop.CropHandle
import pw.komet.app.data.media.crop.CropRect
import pw.komet.app.data.media.crop.CropState
import pw.komet.app.data.media.crop.hitCropHandle
import pw.komet.app.data.media.crop.moveCropHandle
import kotlin.math.abs

/**
 * Everything the crop workspace knows, the original's `_CropWorkspaceState`.
 *
 * It is one object on purpose: a drag handler lives as long as its `pointerInput`, and what
 * it captured from a composition goes stale with the first zoom — it would test the corners
 * where the frame USED to be drawn and move the frame at the old zoom's speed. Asking this
 * holder instead always reads the frame as it is on screen now.
 *
 * Lengths the original gives in logical pixels — how far a corner reaches, how small the
 * frame may get — are multiplied by [density] here, since the workspace measures in device
 * pixels.
 */
@Stable
internal class CropWorkspaceState(
    private val imageWidth: Float,
    private val imageHeight: Float,
    private val initial: CropState?,
    private val scope: CoroutineScope,
    private val density: Float,
) {
    var quarterTurns by mutableIntStateOf(initial?.quarterTurns ?: 0)
        private set
    var flipH by mutableStateOf(initial?.flipH ?: false)
        private set
    var straightenDeg by mutableFloatStateOf(initial?.straightenDeg ?: 0f)
    var viewport by mutableStateOf(Size.Zero)
        private set
    var crop by mutableStateOf<Rect?>(null)
        private set

    private var view by mutableStateOf(CropView(1f, Offset.Zero))
    private var zoomFrom by mutableStateOf<CropView?>(null)
    private var zoomTo by mutableStateOf<CropView?>(null)
    private var zoom by mutableFloatStateOf(1f)
    private var zoomJob: Job? = null
    private var pendingFrame: CropRect? = initial?.cropNorm

    val geometry: CropGeometry
        get() = CropGeometry(
            sourceWidth = imageWidth,
            sourceHeight = imageHeight,
            quarterTurns = quarterTurns,
            flipH = flipH,
            straightenDeg = straightenDeg,
        )

    val liveView: CropView
        get() {
            val from = zoomFrom
            val to = zoomTo
            return if (from != null && to != null) CropView.lerp(from, to, zoom) else view
        }

    /** The frame the editor was opened with is put back once; after that a new size refits. */
    fun layout(size: Size) {
        if (size.width <= 0f || size.height <= 0f) return
        if (crop != null && size == viewport) return
        viewport = size
        val frame = pendingFrame?.scaled(size.width, size.height)?.toRect() ?: fitted()
        pendingFrame = null
        crop = frame
        stopZoom()
        view = CropView.fit(frame, size)
    }

    fun rotate() {
        quarterTurns = (quarterTurns + 1) % 4
        straightenDeg = 0f
        replaceFrame()
    }

    fun flip() {
        flipH = !flipH
    }

    fun reset() {
        quarterTurns = 0
        flipH = false
        straightenDeg = 0f
        replaceFrame()
    }

    fun grab(x: Float, y: Float): Int {
        val frame = crop ?: return CropHandle.NONE
        return hitCropHandle(x, y, liveView.rect(frame, viewport).toCropRect(), CropHandle.REACH_DP * density)
    }

    fun drag(handle: Int, dx: Float, dy: Float) {
        if (handle == CropHandle.NONE) return
        val frame = crop ?: return
        val scale = liveView.scale
        crop = moveCropHandle(
            crop = frame.toCropRect(),
            handle = handle,
            dx = dx / scale,
            dy = dy / scale,
            bounds = geometry.fittedRect(viewport.width, viewport.height),
            minSize = CropHandle.MIN_SIZE_DP * density,
        ).toRect()
    }

    fun release(handle: Int) {
        if (handle != CropHandle.NONE) refit()
    }

    fun result(): CropState? {
        val frame = crop ?: return null
        if (viewport.width <= 0f || viewport.height <= 0f) return null
        return CropState(
            quarterTurns = quarterTurns,
            flipH = flipH,
            straightenDeg = straightenDeg,
            cropNorm = frame.toCropRect().normalized(viewport.width, viewport.height),
        )
    }

    /**
     * Whether DONE has anything to bake, as the original decides: against the state the editor
     * was opened with, or, for a first edit, against the untouched picture.
     */
    fun changes(result: CropState): Boolean =
        if (initial != null) !result.sameAs(initial) else !isIdentity()

    fun isIdentity(): Boolean {
        val frame = crop ?: return true
        val fitted = fitted()
        return quarterTurns == 0 && !flipH && straightenDeg == 0f &&
            abs(frame.left - fitted.left) < density &&
            abs(frame.top - fitted.top) < density &&
            abs(frame.right - fitted.right) < density &&
            abs(frame.bottom - fitted.bottom) < density
    }

    private fun replaceFrame() {
        pendingFrame = null
        if (viewport.width <= 0f || viewport.height <= 0f) return
        crop = fitted()
        refit()
    }

    private fun refit() {
        val frame = crop ?: return
        if (viewport.width <= 0f || viewport.height <= 0f) return
        val start = liveView
        val target = CropView.fit(frame, viewport)
        zoomJob?.cancel()
        zoomFrom = start
        zoomTo = target
        view = target
        zoom = 0f
        zoomJob = scope.launch {
            animate(0f, 1f, animationSpec = tween(ZOOM_MILLIS, easing = EaseOutCubic)) { value, _ -> zoom = value }
            zoomFrom = null
            zoomTo = null
        }
    }

    private fun stopZoom() {
        zoomJob?.cancel()
        zoomJob = null
        zoomFrom = null
        zoomTo = null
    }

    private fun fitted(): Rect = geometry.fittedRect(viewport.width, viewport.height).toRect()

    private companion object {
        const val ZOOM_MILLIS = 260
    }
}

internal fun Rect.toCropRect(): CropRect = CropRect(left, top, right, bottom)

internal fun CropRect.toRect(): Rect = Rect(left, top, right, bottom)
