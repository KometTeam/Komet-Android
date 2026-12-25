package pw.opus

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OggPageTest {
    @Test
    fun `the checksum is the unreflected CRC-32 with no final xor`() {
        assertEquals(0x89a1897f.toInt(), OggPage.crc32("123456789".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun `the header carries the capture pattern, flags, granule, serial and sequence`() {
        val page = OggPage.build(OggPage.END_OF_STREAM, 0x1_0000_0001L, 0x4b6f6d74, 7, listOf(ByteArray(3)))
        val header = ByteBuffer.wrap(page).order(ByteOrder.LITTLE_ENDIAN)

        assertEquals("OggS", String(page, 0, 4, Charsets.US_ASCII))
        assertEquals(0, page[4].toInt())
        assertEquals(OggPage.END_OF_STREAM, page[5].toInt())
        assertEquals(0x1_0000_0001L, header.getLong(6))
        assertEquals(0x4b6f6d74, header.getInt(14))
        assertEquals(7, header.getInt(18))
    }

    @Test
    fun `the checksum is computed with its own field zeroed`() {
        val page = OggPage.build(0, 960, 1, 2, listOf(byteArrayOf(1, 2, 3), byteArrayOf(4)))
        val stored = ByteBuffer.wrap(page).order(ByteOrder.LITTLE_ENDIAN).getInt(22)

        val zeroed = page.copyOf().also { it.fill(0, 22, 26) }

        assertEquals(OggPage.crc32(zeroed), stored)
    }

    @Test
    fun `a packet is laced in 255-byte segments and ends on a shorter one`() {
        val page = OggPage.build(0, 0, 1, 0, listOf(ByteArray(300), ByteArray(255), ByteArray(0)))

        val count = page[26].toInt() and 0xff
        val lacing = page.copyOfRange(27, 27 + count).map { it.toInt() and 0xff }

        assertEquals(listOf(255, 45, 255, 0, 0), lacing)
        assertEquals(27 + count + 555, page.size)
    }

    @Test
    fun `the packets follow the lacing table in order`() {
        val page = OggPage.build(0, 0, 1, 0, listOf(byteArrayOf(9, 8), byteArrayOf(7)))

        assertArrayEquals(byteArrayOf(9, 8, 7), page.copyOfRange(page.size - 3, page.size))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a page refuses more than 255 segments`() {
        OggPage.build(0, 0, 1, 0, List(256) { ByteArray(1) })
    }
}
