package pw.komet.app.frontend.lock

import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotateRad
import androidx.compose.runtime.Composable

/**
 * The original's `LockGlyph`: a padlock drawn by hand so that its shackle can open — lifted and
 * turned about its left foot as [closed] goes from 1 to 0 — with the keyhole cut in [holeColor].
 */
@Composable
fun LockGlyph(closed: Float, color: Color, holeColor: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.width
        val shut = closed.coerceIn(0f, 1f)
        val open = 1f - shut
        val bodyTop = s * 0.45f
        val stroke = s * 0.09f
        val left = s * 0.32f
        val right = s * 0.68f
        val radius = (right - left) / 2f
        val archY = bodyTop - s * 0.1f - open * s * 0.14f
        val shackle = Path().apply {
            moveTo(left, bodyTop + s * 0.04f)
            lineTo(left, archY)
            arcTo(Rect(Offset(left + radius, archY), radius), 180f, 180f, false)
            lineTo(right, bodyTop + s * 0.04f - open * s * 0.2f)
        }
        rotateRad(-open * 0.32f, pivot = Offset(left, bodyTop)) {
            drawPath(shackle, color, style = Stroke(width = stroke, cap = StrokeCap.Round))
        }
        drawRoundRect(color, Offset(s * 0.18f, bodyTop), Size(s * 0.64f, s * 0.47f), CornerRadius(s * 0.12f))
        val center = Offset(s / 2f, bodyTop + s * 0.47f / 2f - s * 0.03f)
        drawCircle(holeColor, s * 0.065f, center)
        drawRoundRect(
            holeColor,
            Offset(center.x - s * 0.03f, center.y + s * 0.08f - s * 0.065f),
            Size(s * 0.06f, s * 0.13f),
            CornerRadius(s * 0.03f),
        )
    }
}
