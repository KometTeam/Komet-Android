package pw.komet.app.core.calls

import java.nio.ByteBuffer
import kolibri.sdk.VideoBufferTooSmall
import kolibri.sdk.VideoFrameInfoHolder
import kotlin.math.roundToInt

internal data class VideoSize(val width: Int, val height: Int) {
    fun rotated(degrees: Int) = if (degrees == 90 || degrees == 270) VideoSize(height, width) else this

    companion object {
        fun forView(width: Int, height: Int): VideoSize? {
            if (width <= 0 || height <= 0) return null
            val scale = minOf(1f, 1280f / maxOf(width, height), 720f / minOf(width, height))
            return VideoSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
        }
    }
}

internal class CameraPixels(val size: VideoSize, val rotation: Int) {
    val upright = size.rotated(rotation)
    private val area = size.width * size.height
    val i420 = ByteArray(area * 3 / 2)
    private var row = ByteArray(size.width)

    fun copyPlane(plane: Int, source: ByteBuffer, rowStride: Int, pixelStride: Int) {
        val width = if (plane == 0) size.width else size.width / 2
        val height = if (plane == 0) size.height else size.height / 2
        val offset = when (plane) {
            0 -> 0
            1 -> area
            else -> area + area / 4
        }
        val start = source.position()
        val rowLength = (width - 1) * pixelStride + 1
        if (row.size < rowLength) row = ByteArray(rowLength)
        val step = when (rotation) {
            90 -> height
            180 -> -1
            270 -> -height
            else -> 1
        }
        try {
            for (y in 0 until height) {
                source.position(start + y * rowStride)
                if (rotation == 0 && pixelStride == 1) {
                    source.get(i420, offset + y * width, width)
                    continue
                }
                source.get(row, 0, rowLength)
                var index = offset + when (rotation) {
                    90 -> height - 1 - y
                    180 -> (height - y) * width - 1
                    270 -> (width - 1) * height + y
                    else -> y * width
                }
                for (x in 0 until width) {
                    i420[index] = row[x * pixelStride]
                    index += step
                }
            }
        } finally {
            source.position(start)
        }
    }
}

internal class PeerPixels(val width: Int, val height: Int) {
    private val step = maxOf(1, (maxOf(width, height) + 1279) / 1280)
    val columns = (width + step - 1) / step
    val rows = (height + step - 1) / step
    val argb = IntArray(columns * rows)

    fun convert(i420: ByteArray) {
        val chromaWidth = (width + 1) / 2
        val uStart = width * height
        val vStart = uStart + chromaWidth * ((height + 1) / 2)
        var index = 0
        for (row in 0 until height step step) {
            val lumaRow = row * width
            val chromaRow = row / 2 * chromaWidth
            for (x in 0 until width step step) {
                val chroma = chromaRow + x / 2
                val y = 298 * ((i420[lumaRow + x].toInt() and 255) - 16) + 128
                val u = (i420[uStart + chroma].toInt() and 255) - 128
                val v = (i420[vStart + chroma].toInt() and 255) - 128
                val red = ((y + 409 * v) shr 8).coerceIn(0, 255)
                val green = ((y - 100 * u - 208 * v) shr 8).coerceIn(0, 255)
                val blue = ((y + 516 * u) shr 8).coerceIn(0, 255)
                argb[index++] = (255 shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
    }
}

internal class PeerFrameBuffer(private val readInto: (ByteArray, VideoFrameInfoHolder) -> Boolean) {
    private val frame = VideoFrameInfoHolder()
    var pixels = ByteArray(640 * 360 * 3 / 2)
        private set

    fun read(): VideoFrameInfoHolder? {
        while (true) {
            try {
                if (!readInto(pixels, frame)) return null
                val width = frame.width
                val height = frame.height
                check(width in 1..4096 && height in 1..4096)
                val chroma = ((width + 1) / 2) * ((height + 1) / 2)
                check(frame.byteCount == width * height + 2 * chroma && frame.byteCount <= pixels.size)
                return frame
            } catch (e: VideoBufferTooSmall) {
                if (e.requiredBytes <= pixels.size || e.requiredBytes > 4096 * 4096 * 3 / 2) throw e
                pixels = ByteArray(e.requiredBytes)
            }
        }
    }
}
