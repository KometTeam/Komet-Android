package pw.komet.app.frontend.widgets

import com.google.zxing.BinaryBitmap
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.RGBLuminanceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrMatrixTest {
    @Test
    fun theFinderCornersAreDark() {
        val matrix = QrMatrix.encode("https://max.ru/komet")
        assertTrue(matrix.isDark(0, 0))
        assertTrue(matrix.isDark(0, matrix.count - 1))
        assertTrue(matrix.isDark(matrix.count - 1, 0))
        assertTrue(!matrix.isDark(-1, 0))
    }

    @Test
    fun theCodeReadsBackAsTheLink() {
        val link = "https://max.ru/join/AbCdEf123"
        val matrix = QrMatrix.encode(link)
        val scale = 4
        val quiet = 4
        val side = (matrix.count + quiet * 2) * scale
        val pixels = IntArray(side * side) { index ->
            val row = index / side / scale - quiet
            val col = index % side / scale - quiet
            if (matrix.isDark(row, col)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))
        assertEquals(link, QRCodeReader().decode(bitmap).text)
    }
}
