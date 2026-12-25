package pw.komet.app.frontend.chats.chat.attach.edit

import android.graphics.BlurMaskFilter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextPainter
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The marks over the picture: a port of the original's `DrawingPainter`.
 *
 * The editor's canvas and the bake both go through here — the bake only scales the canvas
 * first — so what is sent is what was drawn, down to the eraser, which clears pixels inside a
 * layer of its own rather than painting over them.
 */
class MarkupPainter(private val layoutOf: (TextMark) -> TextLayoutResult) {

    fun paint(canvas: Canvas, size: Size, marks: List<EditMark>, live: EditMark? = null) {
        val erases = marks.any { it is StrokeMark && it.tool == DrawTool.Eraser } ||
            (live is StrokeMark && live.tool == DrawTool.Eraser)
        if (erases) canvas.saveLayer(Rect(Offset.Zero, size), Paint())
        marks.forEach { paintMark(canvas, it) }
        live?.let { paintMark(canvas, it) }
        if (erases) canvas.restore()
    }

    private fun paintMark(canvas: Canvas, mark: EditMark) {
        when (mark) {
            is StrokeMark -> paintStroke(canvas, mark)
            is ShapeMark -> paintShape(canvas, mark)
            is TextMark -> paintText(canvas, mark)
        }
    }

    private fun paintStroke(canvas: Canvas, stroke: StrokeMark) {
        val paint = Paint().apply {
            color = stroke.color
            strokeWidth = stroke.width
            strokeCap = StrokeCap.Round
            strokeJoin = StrokeJoin.Round
            style = PaintingStyle.Stroke
        }
        when (stroke.tool) {
            DrawTool.Pen -> Unit
            DrawTool.Marker -> {
                paint.color = stroke.color.copy(alpha = 0.4f)
                paint.strokeWidth = stroke.width * 1.6f
                paint.strokeCap = StrokeCap.Square
            }
            DrawTool.Neon -> {
                val glow = Paint().apply {
                    color = stroke.color.copy(alpha = 0.7f)
                    strokeWidth = stroke.width * 2f
                    strokeCap = StrokeCap.Round
                    strokeJoin = StrokeJoin.Round
                    style = PaintingStyle.Stroke
                    asFrameworkPaint().maskFilter = BlurMaskFilter(GLOW_RADIUS, BlurMaskFilter.Blur.NORMAL)
                }
                drawStrokeGeometry(canvas, stroke, glow)
                paint.color = Color.White
            }
            DrawTool.Eraser -> paint.blendMode = BlendMode.Clear
        }
        drawStrokeGeometry(canvas, stroke, paint)
    }

    private fun drawStrokeGeometry(canvas: Canvas, stroke: StrokeMark, paint: Paint) {
        val points = stroke.points
        if (points.isEmpty()) return
        if (points.size < 2) {
            val dot = Paint().apply {
                color = paint.color
                blendMode = paint.blendMode
                style = PaintingStyle.Fill
                asFrameworkPaint().maskFilter = paint.asFrameworkPaint().maskFilter
            }
            canvas.drawCircle(points.first(), paint.strokeWidth / 2f, dot)
            return
        }
        val path = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (index in 1 until points.size) lineTo(points[index].x, points[index].y)
        }
        canvas.drawPath(path, paint)
    }

    private fun paintShape(canvas: Canvas, shape: ShapeMark) {
        val paint = Paint().apply {
            color = shape.color
            strokeWidth = shape.width
            style = PaintingStyle.Stroke
            strokeCap = StrokeCap.Round
            strokeJoin = StrokeJoin.Round
        }
        val rect = Rect(
            min(shape.start.x, shape.end.x),
            min(shape.start.y, shape.end.y),
            max(shape.start.x, shape.end.x),
            max(shape.start.y, shape.end.y),
        )
        when (shape.kind) {
            ShapeKind.Circle -> canvas.drawOval(rect, paint)
            ShapeKind.Rectangle -> canvas.drawRoundRect(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                CORNER_RADIUS,
                CORNER_RADIUS,
                paint,
            )
            ShapeKind.Star -> canvas.drawPath(starPath(rect), paint)
            ShapeKind.Cloud -> canvas.drawPath(cloudPath(rect), paint)
            ShapeKind.Arrow -> drawArrow(canvas, shape.start, shape.end, paint)
        }
    }

    private fun starPath(rect: Rect): Path {
        val outer = min(abs(rect.width), abs(rect.height)) / 2f
        val inner = outer * 0.45f
        return Path().apply {
            for (index in 0 until 10) {
                val radius = if (index % 2 == 0) outer else inner
                val angle = -HALF_PI + index * (PI / 5f)
                val x = rect.center.x + radius * cos(angle)
                val y = rect.center.y + radius * sin(angle)
                if (index == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }

    private fun cloudPath(rect: Rect): Path {
        fun at(nx: Float, ny: Float) = Offset(rect.left + nx * rect.width, rect.top + ny * rect.height)
        val start = at(0.25f, 0.78f)
        return Path().apply {
            moveTo(start.x, start.y)
            curve(at(0f, 0.78f), at(0f, 0.45f), at(0.22f, 0.42f))
            curve(at(0.2f, 0.12f), at(0.56f, 0.08f), at(0.62f, 0.36f))
            curve(at(0.86f, 0.24f), at(1.02f, 0.5f), at(0.8f, 0.6f))
            curve(at(1.02f, 0.66f), at(0.96f, 0.9f), at(0.74f, 0.8f))
            curve(at(0.7f, 0.98f), at(0.34f, 0.98f), start)
            close()
        }
    }

    private fun Path.curve(first: Offset, second: Offset, end: Offset) =
        cubicTo(first.x, first.y, second.x, second.y, end.x, end.y)

    private fun drawArrow(canvas: Canvas, start: Offset, end: Offset, paint: Paint) {
        canvas.drawLine(start, end, paint)
        val angle = atan2(end.y - start.y, end.x - start.x)
        val length = max(paint.strokeWidth * 4f, MIN_ARROW_HEAD)
        val first = end - Offset(cos(angle - ARROW_SPREAD), sin(angle - ARROW_SPREAD)) * length
        val second = end - Offset(cos(angle + ARROW_SPREAD), sin(angle + ARROW_SPREAD)) * length
        canvas.drawLine(end, first, paint)
        canvas.drawLine(end, second, paint)
    }

    private fun paintText(canvas: Canvas, mark: TextMark) {
        val layout = layoutOf(mark)
        canvas.save()
        canvas.translate(mark.position.x, mark.position.y)
        canvas.rotate(mark.rotation * DEGREES_PER_RADIAN)
        canvas.translate(-layout.size.width / 2f, -layout.size.height / 2f)
        TextPainter.paint(canvas, layout)
        canvas.restore()
    }

    private companion object {
        /** The original's glow is a sigma of 8; Android takes a radius, (σ − 0.5) / 0.57735. */
        const val GLOW_RADIUS = (8f - 0.5f) / 0.57735f
        const val CORNER_RADIUS = 10f
        const val MIN_ARROW_HEAD = 18f
        const val PI = Math.PI.toFloat()
        const val HALF_PI = PI / 2f
        const val ARROW_SPREAD = PI / 7f
        const val DEGREES_PER_RADIAN = 180f / PI
    }
}
