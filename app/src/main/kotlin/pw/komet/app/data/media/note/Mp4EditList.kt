package pw.komet.app.data.media.note

import java.io.File
import java.io.RandomAccessFile

/**
 * MediaRecorder puts an edit list (`edts`) on its tracks to account for B-frames, and the
 * server's validator turns such a video note down — the official client's have none. The
 * original renames the box to `free`: the same size, so nothing moves, and every parser skips
 * a `free` box, which drops the edit list without re-encoding a frame.
 *
 * Deviation: the original renames every `edts` it finds among the first 64 KB of bytes, which
 * would also damage media data that happened to contain those four letters. Here only real
 * box headers are touched, found by walking `moov` and its `trak`s.
 */
object Mp4EditList {
    /** How many edit lists were dropped. */
    fun strip(file: File): Int = RandomAccessFile(file, "rw").use { mp4 ->
        var stripped = 0
        boxes(mp4, 0, mp4.length()).filter { it.type == MOOV }.forEach { moov ->
            boxes(mp4, moov.body, moov.end).filter { it.type == TRAK }.forEach { trak ->
                boxes(mp4, trak.body, trak.end).filter { it.type == EDTS }.forEach { edts ->
                    mp4.seek(edts.start + 4)
                    mp4.write(FREE.toByteArray(Charsets.US_ASCII))
                    stripped++
                }
            }
        }
        stripped
    }

    private class Box(val type: String, val start: Long, val body: Long, val end: Long)

    private fun boxes(mp4: RandomAccessFile, from: Long, to: Long): List<Box> {
        val found = ArrayList<Box>()
        var at = from
        val header = ByteArray(8)
        while (at + 8 <= to) {
            mp4.seek(at)
            mp4.readFully(header)
            val declared = readUInt32(header, 0)
            val type = String(header, 4, 4, Charsets.US_ASCII)
            val (size, headerSize) = when (declared) {
                0L -> (to - at) to 8L
                1L -> {
                    if (at + 16 > to) return found
                    mp4.readLong() to 16L
                }
                else -> declared to 8L
            }
            if (size < headerSize || at + size > to) return found
            found += Box(type, at, at + headerSize, at + size)
            at += size
        }
        return found
    }

    private fun readUInt32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xff) shl 24) or
            ((bytes[offset + 1].toLong() and 0xff) shl 16) or
            ((bytes[offset + 2].toLong() and 0xff) shl 8) or
            (bytes[offset + 3].toLong() and 0xff)

    private const val MOOV = "moov"
    private const val TRAK = "trak"
    private const val EDTS = "edts"
    private const val FREE = "free"
}
