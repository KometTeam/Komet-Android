package pw.komet.app.frontend.chats.chat.attach.video

import android.graphics.Matrix as AndroidMatrix
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.video.VideoGeometry
import pw.komet.app.frontend.chats.chat.attach.edit.EditMark
import pw.komet.app.frontend.chats.chat.attach.edit.MarkupPainter
import kotlin.math.min

/**
 * The editors' picture of a video, the original's `VideoStill`: a frame placed by the
 * geometry, the colour edit on the frame, then the vignette and the drawing over it — the
 * order the export lays them down in. (The original also tints the drawing on the still, which
 * the export never does; this follows the export.)
 */
internal fun DrawScope.drawVideoStill(
    frame: ImageBitmap,
    geometry: VideoGeometry,
    adjust: ColorAdjust,
    marks: List<EditMark> = emptyList(),
    marksCanvas: Size = Size.Zero,
    painter: MarkupPainter? = null,
) {
    val local = geometry.withSource(frame.width.toFloat(), frame.height.toFloat())
    if (local.naturalWidth <= 0f || local.naturalHeight <= 0f) return
    clipRect {
        withTransform({
            scale(size.width / local.naturalWidth, size.height / local.naturalHeight, pivot = Offset.Zero)
            transform(local.outputMatrix())
        }) {
            drawIntoCanvas { canvas ->
                canvas.drawImage(
                    frame,
                    Offset.Zero,
                    Paint().apply {
                        filterQuality = FilterQuality.Medium
                        colorFilter = adjust.colorFilter()
                    },
                )
            }
        }
    }
    drawVideoOverlay(adjust, marks, marksCanvas, painter)
}

/** The vignette and the drawing, as the live preview lays them over the playing video. */
internal fun DrawScope.drawVideoOverlay(
    adjust: ColorAdjust,
    marks: List<EditMark>,
    marksCanvas: Size,
    painter: MarkupPainter?,
) {
    if (adjust.vignette > 0f) {
        drawRect(
            brush = Brush.radialGradient(
                ColorAdjust.VIGNETTE_START to Color.Transparent,
                1f to Color.Black.copy(alpha = adjust.vignetteAlpha),
                center = Offset(size.width / 2f, size.height / 2f),
                radius = ColorAdjust.VIGNETTE_RADIUS * min(size.width, size.height),
            ),
        )
    }
    if (painter == null || marks.isEmpty() || marksCanvas.width <= 0f || marksCanvas.height <= 0f) return
    withTransform({
        clipRect(0f, 0f, size.width, size.height)
        scale(size.width / marksCanvas.width, size.height / marksCanvas.height, pivot = Offset.Zero)
    }) {
        drawIntoCanvas { painter.paint(it, marksCanvas, marks) }
    }
}

/** Source pixels to output pixels, the original's `sourceToOutput`, as a Compose matrix. */
internal fun VideoGeometry.outputMatrix(): Matrix = Matrix().apply {
    translate(offsetX, offsetY)
    if (flipH) scale(-1f, 1f)
    rotateZ(phi * DEGREES_PER_RADIAN)
    translate(-sourceWidth / 2f, -sourceHeight / 2f)
}

/**
 * The same placement for a TextureView, whose content starts stretched over the view: it is
 * first taken back to source pixels, placed, then scaled onto the [viewWidth] box.
 */
internal fun VideoGeometry.textureMatrix(viewWidth: Float, viewHeight: Float): AndroidMatrix =
    AndroidMatrix().apply {
        if (viewWidth <= 0f || viewHeight <= 0f || naturalWidth <= 0f) return@apply
        setScale(sourceWidth / viewWidth, sourceHeight / viewHeight)
        postTranslate(-sourceWidth / 2f, -sourceHeight / 2f)
        postRotate(phi * DEGREES_PER_RADIAN)
        if (flipH) postScale(-1f, 1f)
        postTranslate(offsetX, offsetY)
        postScale(viewWidth / naturalWidth, viewHeight / naturalHeight)
    }

internal fun ColorAdjust.colorFilter(): ColorFilter? =
    if (colorPristine) null else ColorFilter.colorMatrix(ColorMatrix(matrix()))

private const val DEGREES_PER_RADIAN = (180.0 / Math.PI).toFloat()
