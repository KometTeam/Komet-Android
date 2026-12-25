package pw.komet.app.frontend.widgets

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.Dp
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** The dark modules of a QR code, error correction H as the original's — room for a picture in the middle. */
class QrMatrix(val count: Int, private val dark: BooleanArray) {
    fun isDark(row: Int, col: Int): Boolean =
        row in 0 until count && col in 0 until count && dark[row * count + col]

    companion object {
        fun encode(data: String): QrMatrix {
            val code = Encoder.encode(data, ErrorCorrectionLevel.H, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
            val matrix = code.matrix
            val count = matrix.width
            val dark = BooleanArray(count * count) { matrix.get(it % count, it / count).toInt() == 1 }
            return QrMatrix(count, dark)
        }
    }
}

/**
 * The original's `QrCodeView`: modules drawn as one path whose corners round off wherever a
 * module has no dark neighbour, the three finder squares drawn as rounded rings, and — when
 * [center] is given — a round hole in the middle, a module wider than [centerRatio], for it.
 */
@Composable
fun QrCodeView(
    data: String,
    size: Dp,
    moduleColor: Color,
    modifier: Modifier = Modifier,
    centerRatio: Float = 0.24f,
    center: (@Composable () -> Unit)? = null,
) {
    val encoded by key(data) {
        produceState<QrMatrix?>(null) {
            value = withContext(Dispatchers.Default) { runCatching { QrMatrix.encode(data) }.getOrNull() }
        }
    }
    val matrix = encoded ?: return
    val holeRatio = if (center == null) 0f else centerRatio
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Spacer(Modifier.size(size).drawWithCache {
            val cell = this.size.minDimension / matrix.count
            val modules = modulePath(matrix, cell, holeRatio)
            val finders = Path().apply {
                fillType = PathFillType.EvenOdd
                addFinder(cell, 0, 0)
                addFinder(cell, 0, matrix.count - 7)
                addFinder(cell, matrix.count - 7, 0)
            }
            onDrawBehind {
                drawPath(modules, moduleColor)
                drawPath(finders, moduleColor)
            }
        })
        if (center != null) Box(Modifier.size(size * centerRatio), contentAlignment = Alignment.Center) { center() }
    }
}

private const val BLEED = 0.3f

private fun modulePath(matrix: QrMatrix, cell: Float, holeRatio: Float): Path {
    val count = matrix.count
    val side = count * cell
    val holeRadius = if (holeRatio <= 0f) 0f else side * holeRatio / 2f + cell

    fun isFinder(row: Int, col: Int): Boolean {
        val top = row < 7
        val bottom = row >= count - 7
        val left = col < 7
        val right = col >= count - 7
        return (top && left) || (top && right) || (bottom && left)
    }

    fun isDark(row: Int, col: Int): Boolean {
        if (row < 0 || col < 0 || row >= count || col >= count) return false
        if (isFinder(row, col)) return false
        if (holeRadius > 0f) {
            val dx = (col + 0.5f) * cell - side / 2f
            val dy = (row + 0.5f) * cell - side / 2f
            if (dx * dx + dy * dy <= holeRadius * holeRadius) return false
        }
        return matrix.isDark(row, col)
    }

    val radius = CornerRadius(cell / 2f)
    val path = Path()
    for (row in 0 until count) {
        for (col in 0 until count) {
            if (!isDark(row, col)) continue
            val up = isDark(row - 1, col)
            val down = isDark(row + 1, col)
            val left = isDark(row, col - 1)
            val right = isDark(row, col + 1)
            path.addRoundRect(
                RoundRect(
                    rect = Rect(Offset(col * cell - BLEED, row * cell - BLEED), Size(cell + BLEED * 2, cell + BLEED * 2)),
                    topLeft = if (up || left) CornerRadius.Zero else radius,
                    topRight = if (up || right) CornerRadius.Zero else radius,
                    bottomLeft = if (down || left) CornerRadius.Zero else radius,
                    bottomRight = if (down || right) CornerRadius.Zero else radius,
                ),
            )
        }
    }
    return path
}

private fun Path.addFinder(cell: Float, row: Int, col: Int) {
    val outer = Rect(Offset(col * cell, row * cell), Size(cell * 7, cell * 7))
    addRoundRect(RoundRect(outer, CornerRadius(cell * 2)))
    addRoundRect(RoundRect(outer.deflate(cell), CornerRadius(cell * 1.4f)))
    addRoundRect(RoundRect(outer.deflate(cell * 2), CornerRadius(cell * 1.1f)))
}
