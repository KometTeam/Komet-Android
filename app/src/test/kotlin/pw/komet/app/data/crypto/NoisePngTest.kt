package pw.komet.app.data.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Random
import java.util.zip.CRC32
import java.util.zip.Deflater

class NoisePngTest {
    @Test
    fun theBlobComesBackFollowedOnlyByPadding() {
        val blob = ByteArray(10_001) { (it * 31 + 7).toByte() }
        val png = NoisePng.wrap(blob, Random(1))!!
        val back = NoisePng.unwrap(png)!!
        assertEquals(0, back.size % 3)
        assertArrayEquals(blob, back.copyOf(blob.size))
    }

    @Test
    fun theSizeIsTheSmallestSquareishFrame() {
        val png = NoisePng.wrap(ByteArray(300), Random(1))!!
        assertEquals(10, readBe32(png, 16))
        assertEquals(10, readBe32(png, 20))
    }

    @Test
    fun anOrdinaryPictureIsNotTakenForOne() {
        assertNull(NoisePng.unwrap(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)))
        val rgba = png(width = 2, height = 1, colorType = 6, rows = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8))
        assertNull(NoisePng.unwrap(rgba))
    }

    @Test
    fun filteredRowsAreUndone() {
        val rows = byteArrayOf(1, 10, 20, 30, 5, 5, 5, 2, 1, 1, 1, 0, 0, 0)
        val back = NoisePng.unwrap(png(width = 2, height = 2, colorType = 2, rows = rows))!!
        assertArrayEquals(byteArrayOf(10, 20, 30, 15, 25, 35, 11, 21, 31, 15, 25, 35), back)
    }

    private fun png(width: Int, height: Int, colorType: Int, rows: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        chunk(out, "IHDR", be32(width) + be32(height) + byteArrayOf(8, colorType.toByte(), 0, 0, 0))
        val deflater = Deflater().apply { setInput(rows); finish() }
        val buffer = ByteArray(1024)
        val n = deflater.deflate(buffer)
        chunk(out, "IDAT", buffer.copyOf(n))
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        out.write(be32(data.size))
        out.write(type.toByteArray())
        out.write(data)
        out.write(be32(CRC32().apply { update(type.toByteArray()); update(data) }.value.toInt()))
    }

    private fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    private fun readBe32(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)
}
