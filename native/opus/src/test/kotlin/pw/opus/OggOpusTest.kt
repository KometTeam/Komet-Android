package pw.opus

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OggOpusTest {
    private class Page(val type: Int, val granule: Long, val serial: Int, val sequence: Int, val packets: List<ByteArray>)

    private fun pages(file: ByteArray): List<Page> {
        val buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        val result = ArrayList<Page>()
        var offset = 0
        while (offset < file.size) {
            assertEquals("OggS", String(file, offset, 4, Charsets.US_ASCII))
            val count = file[offset + 26].toInt() and 0xff
            val lacing = (0 until count).map { file[offset + 27 + it].toInt() and 0xff }
            val packets = ArrayList<ByteArray>()
            var body = offset + 27 + count
            var current = 0
            lacing.forEach { segment ->
                current += segment
                if (segment < 255) {
                    packets += file.copyOfRange(body, body + current)
                    body += current
                    current = 0
                }
            }
            val size = body - offset
            val page = file.copyOfRange(offset, offset + size)
            val stored = buffer.getInt(offset + 22)
            assertEquals(OggPage.crc32(page.also { it.fill(0, 22, 26) }), stored)
            result += Page(
                type = file[offset + 5].toInt(),
                granule = buffer.getLong(offset + 6),
                serial = buffer.getInt(offset + 14),
                sequence = buffer.getInt(offset + 18),
                packets = packets,
            )
            offset += size
        }
        return result
    }

    @Test
    fun `the first page opens the stream with OpusHead for mono 48 kHz and pre-skip 312`() {
        val head = pages(OggOpus.build(listOf(ByteArray(10)), 960)).first()

        val expected = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusHead".toByteArray(Charsets.US_ASCII))
            .put(1).put(1).putShort(312).putInt(48_000).putShort(0).put(0)
            .array()
        assertEquals(OggPage.BEGINNING_OF_STREAM, head.type)
        assertEquals(0L, head.granule)
        assertArrayEquals(expected, head.packets.single())
    }

    @Test
    fun `the second page carries the vendor and no comments`() {
        val tags = pages(OggOpus.build(listOf(ByteArray(10)), 960))[1]

        val vendor = "libopus unknown".toByteArray(Charsets.US_ASCII)
        val expected = ByteBuffer.allocate(8 + 4 + vendor.size + 4).order(ByteOrder.LITTLE_ENDIAN)
            .put("OpusTags".toByteArray(Charsets.US_ASCII))
            .putInt(vendor.size).put(vendor).putInt(0)
            .array()
        assertEquals(0, tags.type)
        assertArrayEquals(expected, tags.packets.single())
    }

    @Test
    fun `every page has the client's serial and a running sequence`() {
        val all = pages(OggOpus.build(List(300) { ByteArray(10) }, 300L * 960))

        assertEquals(List(all.size) { 0x4b6f6d74 }, all.map { it.serial })
        assertEquals(List(all.size) { it }, all.map { it.sequence })
    }

    @Test
    fun `audio pages break before the lacing overflows and count granules past the pre-skip`() {
        val packets = List(300) { index -> byteArrayOf(index.toByte()) }

        val audio = pages(OggOpus.build(packets, 300L * 960 - 500)).drop(2)

        assertEquals(listOf(255, 45), audio.map { it.packets.size })
        assertEquals(255L * 960 + 312, audio[0].granule)
        assertEquals(0, audio[0].type)
        assertArrayEquals(packets.flatMap { it.toList() }.toByteArray(), audio.flatMap { it.packets }.flatMap { it.toList() }.toByteArray())
    }

    @Test
    fun `the last page ends the stream at the true length, not the padded one`() {
        val last = pages(OggOpus.build(List(3) { ByteArray(40) }, 2L * 960 + 17)).last()

        assertEquals(OggPage.END_OF_STREAM, last.type)
        assertEquals(2L * 960 + 17 + 312, last.granule)
    }

    @Test
    fun `a packet of several segments counts all of them against the page`() {
        val packets = List(3) { ByteArray(255 * 100) }

        val audio = pages(OggOpus.build(packets, 3L * 960)).drop(2)

        assertEquals(listOf(2, 1), audio.map { it.packets.size })
    }
}
