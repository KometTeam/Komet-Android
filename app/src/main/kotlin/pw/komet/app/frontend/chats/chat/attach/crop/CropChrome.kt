package pw.komet.app.frontend.chats.chat.attach.crop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.frontend.chats.chat.attach.EditorPanel
import pw.komet.app.frontend.chats.chat.attach.clickableNoRipple
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The frame over the picture: the original's `paintCropChrome`, rule for rule. Its widths
 * and lengths are logical pixels there, so they are dp here.
 */
internal fun DrawScope.drawCropChrome(crop: Rect) {
    val outside = Path.combine(
        PathOperation.Difference,
        Path().apply { addRect(Rect(Offset.Zero, size)) },
        Path().apply { addRect(crop) },
    )
    drawPath(outside, Color.Black.copy(alpha = 0.55f))

    repeat(2) { index ->
        val step = index + 1
        val x = crop.left + crop.width * step / 3f
        val y = crop.top + crop.height * step / 3f
        drawLine(Color.White.copy(alpha = 0.4f), Offset(x, crop.top), Offset(x, crop.bottom), 0.7.dp.toPx())
        drawLine(Color.White.copy(alpha = 0.4f), Offset(crop.left, y), Offset(crop.right, y), 0.7.dp.toPx())
    }
    drawRect(
        color = Color.White.copy(alpha = 0.7f),
        topLeft = crop.topLeft,
        size = Size(crop.width, crop.height),
        style = Stroke(width = 1.dp.toPx()),
    )

    val length = 20.dp.toPx()
    val bracket = 3.dp.toPx()
    fun corner(at: Offset, dx: Float, dy: Float) {
        drawLine(Color.White, at, Offset(at.x + dx, at.y), strokeWidth = bracket, cap = StrokeCap.Round)
        drawLine(Color.White, at, Offset(at.x, at.y + dy), strokeWidth = bracket, cap = StrokeCap.Round)
    }
    corner(crop.topLeft, length, length)
    corner(crop.topRight, -length, length)
    corner(crop.bottomLeft, length, -length)
    corner(crop.bottomRight, -length, -length)
}

@Composable
internal fun CropTools(
    straightenDeg: Float,
    flipped: Boolean,
    accent: Color,
    onStraighten: (Float) -> Unit,
    onFlip: () -> Unit,
    onRotate: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clickableNoRipple(onFlip), contentAlignment = Alignment.Center) {
            SymbolIcon(Symbols.flip, color = if (flipped) accent else Color.White, size = 24.dp)
        }
        StraightenRuler(
            value = straightenDeg,
            accent = accent,
            onChanged = onStraighten,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.size(48.dp).clickableNoRipple(onRotate), contentAlignment = Alignment.Center) {
            SymbolIcon(Symbols.rotate_90_degrees_ccw, color = Color.White, size = 24.dp)
        }
    }
}

/**
 * The original's `StraightenRuler`: dragging moves the picture under a fixed needle at
 * 0.22° a logical pixel — a dp, not a device pixel, or the angle runs away from the finger
 * at triple speed — a double tap puts it back to zero, and the reach is ±45°.
 */
@Composable
private fun StraightenRuler(
    value: Float,
    accent: Color,
    onChanged: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val live by rememberUpdatedState(value)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    Canvas(
        modifier
            .height(56.dp)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onChanged(0f) })
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, dragged ->
                    change.consume()
                    onChanged((live - dragged.toDp().value * DEGREES_PER_DP).coerceIn(-45f, 45f))
                }
            },
    ) {
        val centerX = size.width / 2f
        val pixelsPerDegree = with(density) { 6.dp.toPx() }
        val baseY = size.height - with(density) { 6.dp.toPx() }
        for (degree in -60..60) {
            val x = centerX + (degree - value) * pixelsPerDegree
            if (x < 0f || x > size.width) continue
            val major = degree % 5 == 0
            val height = with(density) { (if (major) 14 else 8).dp.toPx() }
            drawLine(
                color = Color.White.copy(alpha = if (major) 0.85f else 0.4f),
                start = Offset(x, baseY - height),
                end = Offset(x, baseY),
                strokeWidth = with(density) { 1.dp.toPx() },
            )
        }
        val label = "%.1f°".format(Locale.US, value).replace('.', ',')
        val measured = measurer.measure(
            text = label,
            style = TextStyle(color = Color.White, fontSize = 13.sp, fontStyle = FontStyle.Italic),
        )
        drawText(measured, topLeft = Offset(centerX - measured.size.width / 2f, 0f))
        drawLine(
            color = accent,
            start = Offset(centerX, baseY - with(density) { 18.dp.toPx() }),
            end = Offset(centerX, baseY + with(density) { 2.dp.toPx() }),
            strokeWidth = with(density) { 2.dp.toPx() },
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun CropActions(
    accent: Color,
    busy: Boolean,
    onCancel: () -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(EditorPanel)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CropAction(stringResource(R.string.photo_editor_cancel), Color.White, FontWeight.W400, onCancel)
        CropAction(stringResource(R.string.photo_editor_reset), Color.White, FontWeight.W400, onReset)
        CropAction(
            text = stringResource(R.string.photo_editor_done),
            color = if (busy) Color.White.copy(alpha = 0.38f) else accent,
            weight = FontWeight.W600,
            onTap = { if (!busy) onDone() },
        )
    }
}

@Composable
private fun CropAction(text: String, color: Color, weight: FontWeight, onTap: () -> Unit) {
    Box(
        Modifier.clickableNoRipple(onTap).padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = color, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = weight)
    }
}


private const val DEGREES_PER_DP = 0.22f
