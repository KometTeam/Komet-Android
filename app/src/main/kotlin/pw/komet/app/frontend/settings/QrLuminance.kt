package pw.komet.app.frontend.settings

import com.google.zxing.BarcodeFormat
import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** A code read from a frame: its text and the centres of its finder patterns in the frame's pixels. */
internal data class DecodedQr(val text: String, val points: List<Pair<Float, Float>>)

/**
 * Reads a QR code out of a luminance plane. A web sign-in's code is drawn with rounded modules and
 * rounded finder rings, and zxing's default local thresholding loses it at the first blur a camera
 * on a monitor gives (checked on the real web.max.ru code: one attempt failed nearly every noisy
 * frame); a global threshold reads it, and a frame halved by averaging reads it when the code is
 * large and soft. A code may also be light on dark (a dark theme), which zxing reads only inverted.
 * So each frame is tried with the local then the global threshold, as it is and inverted, at full
 * size then at half — the first that reads wins. Pure, so `QrLuminanceTest` feeds it drawn frames.
 */
internal object QrLuminance {
    private val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))

    fun decode(data: ByteArray, stride: Int, width: Int, height: Int): DecodedQr? {
        val full = runCatching { PlanarYUVLuminanceSource(data, stride, height, 0, 0, width, height, false) }
            .getOrNull() ?: return null
        attempt(full, 1f)?.let { return it }
        if (width < MIN_HALVED_SIDE * 2 || height < MIN_HALVED_SIDE * 2) return null
        val halfWidth = width / 2
        val halfHeight = height / 2
        val halved = ByteArray(halfWidth * halfHeight)
        for (y in 0 until halfHeight) {
            val top = 2 * y * stride
            val bottom = top + stride
            for (x in 0 until halfWidth) {
                val left = 2 * x
                val sum = (data[top + left].toInt() and 0xFF) + (data[top + left + 1].toInt() and 0xFF) +
                    (data[bottom + left].toInt() and 0xFF) + (data[bottom + left + 1].toInt() and 0xFF)
                halved[y * halfWidth + x] = (sum shr 2).toByte()
            }
        }
        val half = PlanarYUVLuminanceSource(halved, halfWidth, halfHeight, 0, 0, halfWidth, halfHeight, false)
        return attempt(half, 2f)
    }

    private fun attempt(source: LuminanceSource, scale: Float): DecodedQr? =
        read(source, scale) ?: read(source.invert(), scale)

    private fun read(source: LuminanceSource, scale: Float): DecodedQr? {
        for (binarizer in listOf<(LuminanceSource) -> Binarizer>(::HybridBinarizer, ::GlobalHistogramBinarizer)) {
            val reader = QRCodeReader()
            val result = try {
                reader.decode(BinaryBitmap(binarizer(source)), hints)
            } catch (_: ReaderException) {
                continue
            } catch (_: IllegalArgumentException) {
                continue
            }
            val text = result.text?.takeIf { it.isNotBlank() } ?: continue
            val points = result.resultPoints.orEmpty().filterNotNull().map { it.x * scale to it.y * scale }
            return DecodedQr(text, points)
        }
        return null
    }

    private const val MIN_HALVED_SIDE = 160
}
