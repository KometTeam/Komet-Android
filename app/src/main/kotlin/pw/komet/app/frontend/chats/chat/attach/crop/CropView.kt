package pw.komet.app.frontend.chats.chat.attach.crop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import pw.komet.app.data.media.crop.CropGeometry
import pw.komet.app.data.media.crop.CropRect
import kotlin.math.min

/**
 * How closely the workspace looks at the frame: the original zooms the whole scene so the
 * crop fills the viewport after every drag, which is what makes a small frame workable.
 */
internal data class CropView(val scale: Float, val focus: Offset) {
    fun toDisplay(logical: Offset, viewport: Size): Offset =
        Offset(viewport.width / 2f, viewport.height / 2f) + (logical - focus) * scale

    fun rect(logical: Rect, viewport: Size): Rect = Rect(
        toDisplay(logical.topLeft, viewport),
        toDisplay(logical.bottomRight, viewport),
    )

    fun matrix(viewport: Size): Matrix = Matrix().apply {
        translate(viewport.width / 2f, viewport.height / 2f)
        scale(scale, scale)
        translate(-focus.x, -focus.y)
    }

    /**
     * Where the picture's pixels land on screen: first where the geometry puts them under the
     * frame, then where this view shows that. Compose's `a *= b` applies `a` FIRST — the
     * reverse of the original's `Matrix4.multiply` — so the view is multiplied in last; the
     * other way round the picture slides out from under the frame as soon as the view zooms.
     */
    fun pictureMatrix(
        geometry: CropGeometry,
        crop: Rect,
        viewport: Size,
        imageWidth: Float,
        imageHeight: Float,
    ): Matrix {
        val fit = geometry.scaleFor(
            viewport.width,
            viewport.height,
            CropRect(crop.left, crop.top, crop.right, crop.bottom),
        )
        return Matrix().apply {
            translate(viewport.width / 2f, viewport.height / 2f)
            if (geometry.flipH) scale(-1f, 1f)
            rotateZ(geometry.degrees)
            scale(fit, fit)
            translate(-imageWidth / 2f, -imageHeight / 2f)
            timesAssign(matrix(viewport))
        }
    }

    companion object {
        fun fit(crop: Rect, viewport: Size): CropView {
            if (crop.width <= 0f || crop.height <= 0f || viewport.width <= 0f) {
                return CropView(1f, crop.center)
            }
            return CropView(
                scale = min(
                    viewport.width * CropGeometry.MARGIN / crop.width,
                    viewport.height * CropGeometry.MARGIN / crop.height,
                ),
                focus = crop.center,
            )
        }

        fun lerp(from: CropView, to: CropView, t: Float): CropView = CropView(
            scale = from.scale + (to.scale - from.scale) * t,
            focus = from.focus + (to.focus - from.focus) * t,
        )
    }
}
