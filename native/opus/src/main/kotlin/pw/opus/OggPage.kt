package pw.opus

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One Ogg page, byte for byte as the original's `ogg_page_writer.dart` lays it out: the
 * 27-byte header, the lacing table, the packets, and a CRC over all of it computed with the
 * CRC field zeroed.
 */
internal object OggPage {
    const val MAX_SEGMENTS = 255
    const val BEGINNING_OF_STREAM = 0x02
    const val END_OF_STREAM = 0x04

    private const val HEADER_SIZE = 27
    private const val CRC_OFFSET = 22

    /** A packet of exactly N×255 bytes takes one extra zero-length segment to end it. */
    fun segmentsFor(length: Int): Int = length / 255 + 1

    fun build(
        headerType: Int,
        granulePosition: Long,
        serial: Int,
        sequence: Int,
        packets: List<ByteArray>,
    ): ByteArray {
        val segments = packets.sumOf { segmentsFor(it.size) }
        require(segments <= MAX_SEGMENTS) { "a page holds at most $MAX_SEGMENTS segments" }
        val bodySize = packets.sumOf { it.size }
        val out = ByteBuffer.allocate(HEADER_SIZE + segments + bodySize).order(ByteOrder.LITTLE_ENDIAN)

        out.put('O'.code.toByte()).put('g'.code.toByte()).put('g'.code.toByte()).put('S'.code.toByte())
        out.put(0)
        out.put(headerType.toByte())
        out.putLong(granulePosition)
        out.putInt(serial)
        out.putInt(sequence)
        out.putInt(0)
        out.put(segments.toByte())
        packets.forEach { packet ->
            var remaining = packet.size
            while (remaining >= 255) {
                out.put(255.toByte())
                remaining -= 255
            }
            out.put(remaining.toByte())
        }
        packets.forEach(out::put)

        val bytes = out.array()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(CRC_OFFSET, crc32(bytes))
        return bytes
    }

    /** Ogg's CRC: polynomial 0x04C11DB7, most significant bit first, no reflection, no final xor. */
    fun crc32(bytes: ByteArray): Int {
        var crc = 0
        for (byte in bytes) {
            crc = (crc shl 8) xor TABLE[((crc ushr 24) xor (byte.toInt() and 0xff)) and 0xff]
        }
        return crc
    }

    private val TABLE = IntArray(256) { index ->
        var value = index shl 24
        repeat(8) {
            value = if (value and 0x80000000.toInt() != 0) (value shl 1) xor 0x04c11db7 else value shl 1
        }
        value
    }
}
