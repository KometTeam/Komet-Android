package pw.komet.app.data.media.note

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

class Mp4EditListTest {
    private fun box(type: String, vararg children: ByteArray): ByteArray {
        val body = children.fold(ByteArray(0)) { all, child -> all + child }
        return ByteBuffer.allocate(8 + body.size)
            .putInt(8 + body.size)
            .put(type.toByteArray(Charsets.US_ASCII))
            .put(body)
            .array()
    }

    private fun raw(type: String, payload: ByteArray) = box(type, payload)

    private fun mp4(vararg boxes: ByteArray): File = File.createTempFile("note", ".mp4").apply {
        deleteOnExit()
        writeBytes(ByteArrayOutputStream().apply { boxes.forEach(::write) }.toByteArray())
    }

    private fun types(bytes: ByteArray): List<String> =
        (0..bytes.size - 4).map { String(bytes, it, 4, Charsets.US_ASCII) }

    @Test
    fun `the edit list of every track becomes free space of the same size`() {
        val video = box("trak", raw("tkhd", ByteArray(12)), box("edts", raw("elst", ByteArray(16))), raw("mdia", ByteArray(4)))
        val audio = box("trak", raw("tkhd", ByteArray(12)), box("edts", raw("elst", ByteArray(16))))
        val file = mp4(raw("ftyp", ByteArray(8)), box("moov", raw("mvhd", ByteArray(20)), video, audio), raw("mdat", ByteArray(32)))
        val before = file.readBytes()

        val stripped = Mp4EditList.strip(file)

        val after = file.readBytes()
        assertEquals(2, stripped)
        assertEquals(before.size, after.size)
        assertEquals(0, types(after).count { it == "edts" })
        assertEquals(2, types(after).count { it == "free" })
        assertEquals(2, types(after).count { it == "elst" })
    }

    @Test
    fun `the letters edts inside the media data are left alone`() {
        val payload = "xxedtsxx".toByteArray(Charsets.US_ASCII)
        val file = mp4(raw("ftyp", ByteArray(8)), raw("mdat", payload), box("moov", box("trak", raw("tkhd", ByteArray(4)))))

        val stripped = Mp4EditList.strip(file)

        assertEquals(0, stripped)
        assertArrayEquals(payload, file.readBytes().copyOfRange(16 + 8, 16 + 8 + payload.size))
    }

    @Test
    fun `a file cut short is walked as far as it goes and not damaged`() {
        val whole = box("moov", box("trak", box("edts", raw("elst", ByteArray(16)))))
        val file = mp4(raw("ftyp", ByteArray(8)), whole.copyOf(whole.size - 10))
        val before = file.readBytes()

        Mp4EditList.strip(file)

        assertArrayEquals(before, file.readBytes())
    }
}
