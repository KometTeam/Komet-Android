package pw.komet.app.data.crypto

import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.Random
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The original's `noise_png.dart`: an encrypted photo travels as a valid RGB8 PNG whose pixels
 * are the blob's bytes, the last row padded with random ones, so the server stores and serves
 * it as an ordinary picture. [unwrap] reads back only that shape — 8-bit RGB, not interlaced —
 * and inflates no more than the header promises.
 */
object NoisePng {
    private const val CHANNELS = 3
    private const val MAX_DIMENSION = 16384
    const val MAX_DECODED_BYTES = 32 * 1024 * 1024

    /** Deflate cannot pack tighter than this, so a header promising more than its data can hold is not ours. */
    private const val MAX_DEFLATE_RATIO = 1032L
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    fun wrap(blob: ByteArray, random: Random = SecureRandom()): ByteArray? {
        val pixels = (blob.size + CHANNELS - 1) / CHANNELS
        val width = max(1, ceil(sqrt(pixels.toDouble())).toInt())
        if (width > MAX_DIMENSION) return null
        val height = max(1, (pixels + width - 1) / width)
        val stride = width * CHANNELS
        if (height > MAX_DIMENSION || (stride + 1).toLong() * height > MAX_DECODED_BYTES) return null
        val raw = ByteArray((stride + 1) * height)
        var source = 0
        val noise = ByteArray(1)
        for (row in 0 until height) {
            val start = row * (stride + 1) + 1
            for (column in 0 until stride) {
                raw[start + column] = if (source < blob.size) {
                    blob[source]
                } else {
                    random.nextBytes(noise)
                    noise[0]
                }
                source++
            }
        }
        val out = ByteArrayOutputStream(raw.size / 2 + 64)
        out.write(SIGNATURE)
        val header = be32(width) + be32(height) + byteArrayOf(8, 2, 0, 0, 0)
        chunk(out, "IHDR", header)
        chunk(out, "IDAT", deflate(raw))
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    fun unwrap(png: ByteArray): ByteArray? {
        if (png.size < SIGNATURE.size + 8 || png.size > MAX_DECODED_BYTES + 1024 * 1024) return null
        for (i in SIGNATURE.indices) if (png[i] != SIGNATURE[i]) return null
        var offset = SIGNATURE.size
        var width = 0
        var height = 0
        val idat = ByteArrayOutputStream()
        while (offset + 8 <= png.size) {
            val length = readBe32(png, offset)
            val type = String(png, offset + 4, 4, Charsets.ISO_8859_1)
            val dataStart = offset + 8
            val dataEnd = dataStart.toLong() + length
            if (length < 0 || dataEnd + 4 > png.size) return null
            when (type) {
                "IHDR" -> {
                    if (length != 13) return null
                    width = readBe32(png, dataStart)
                    height = readBe32(png, dataStart + 4)
                    val depth = png[dataStart + 8].toInt()
                    val color = png[dataStart + 9].toInt()
                    val interlace = png[dataStart + 12].toInt()
                    if (depth != 8 || color != 2 || interlace != 0) return null
                    if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION) return null
                    if ((width.toLong() * CHANNELS + 1) * height > MAX_DECODED_BYTES) return null
                }
                "IDAT" -> idat.write(png, dataStart, length)
            }
            if (type == "IEND") break
            offset = (dataEnd + 4).toInt()
        }
        if (width == 0 || height == 0) return null
        val stride = width * CHANNELS
        if ((stride + 1L) * height > idat.size() * MAX_DEFLATE_RATIO) return null
        val inflated = inflateBounded(idat.toByteArray(), (stride + 1) * height) ?: return null
        val out = ByteArray(stride * height)
        val previous = IntArray(stride)
        val current = IntArray(stride)
        for (row in 0 until height) {
            val start = row * (stride + 1)
            val filter = inflated[start].toInt() and 0xFF
            for (i in 0 until stride) {
                val left = if (i >= CHANNELS) current[i - CHANNELS] else 0
                val up = previous[i]
                val upLeft = if (i >= CHANNELS) previous[i - CHANNELS] else 0
                val predictor = when (filter) {
                    0 -> 0
                    1 -> left
                    2 -> up
                    3 -> (left + up) shr 1
                    4 -> paeth(left, up, upLeft)
                    else -> return null
                }
                current[i] = ((inflated[start + 1 + i].toInt() and 0xFF) + predictor) and 0xFF
                out[row * stride + i] = current[i].toByte()
            }
            current.copyInto(previous)
        }
        return out
    }

    private fun inflateBounded(input: ByteArray, limit: Int): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(input)
            val out = ByteArray(limit)
            var filled = 0
            while (filled < limit) {
                val n = inflater.inflate(out, filled, limit - filled)
                if (n == 0) {
                    if (inflater.finished() || inflater.needsInput() || inflater.needsDictionary()) break
                }
                filled += n
            }
            if (filled < limit) null else out
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun deflate(raw: ByteArray): ByteArray {
        val deflater = Deflater(1)
        try {
            deflater.setInput(raw)
            deflater.finish()
            val out = ByteArrayOutputStream(raw.size / 2 + 64)
            val buffer = ByteArray(64 * 1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buffer)
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.ISO_8859_1)
        out.write(be32(data.size))
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }
        out.write(be32(crc.value.toInt()))
    }

    private fun be32(value: Int) = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())

    private fun readBe32(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or (bytes[offset + 3].toInt() and 0xFF)

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
    }
}
