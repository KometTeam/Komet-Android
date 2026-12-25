package pw.opus

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Ogg Opus exactly as the official client writes a voice message: mono, 48 kHz, 20 ms
 * frames, pre-skip 312, vendor "libopus unknown" — the original's `OpusOggEncoder`.
 *
 * The format is not a matter of taste. The CDN accepts this one and processes it; a voice
 * the platform encoder produced is left `attachment.not.ready` for good, which is why the
 * original carries its own libopus even where the system has an Opus encoder.
 */
object OggOpus {
    const val SAMPLE_RATE = 48_000
    const val CHANNELS = 1
    const val FRAME_SAMPLES = 960
    const val PRE_SKIP = 312
    const val SERIAL = 0x4b6f6d74
    const val VENDOR = "libopus unknown"

    /** OPUS_APPLICATION_AUDIO — what the original's encoder is opened with. */
    const val APPLICATION_AUDIO = 2049

    /**
     * The whole file from its packets. The two header pages come first, then as many
     * audio pages as the lacing needs; the last is flagged end-of-stream and its granule
     * position is the true sample count, not the padded one.
     */
    fun build(packets: List<ByteArray>, totalSamples: Long): ByteArray {
        val pages = ArrayList<ByteArray>()
        var sequence = 0
        pages += OggPage.build(OggPage.BEGINNING_OF_STREAM, 0, SERIAL, sequence++, listOf(opusHead()))
        pages += OggPage.build(0, 0, SERIAL, sequence++, listOf(opusTags()))

        var pagePackets = ArrayList<ByteArray>()
        var pageSegments = 0
        var samples = 0L
        fun flush(last: Boolean) {
            val granule = (if (last) totalSamples else samples) + PRE_SKIP
            val type = if (last) OggPage.END_OF_STREAM else 0
            pages += OggPage.build(type, granule, SERIAL, sequence++, pagePackets)
            pagePackets = ArrayList()
            pageSegments = 0
        }
        packets.forEach { packet ->
            val segments = OggPage.segmentsFor(packet.size)
            if (pagePackets.isNotEmpty() && pageSegments + segments > OggPage.MAX_SEGMENTS) flush(last = false)
            pagePackets += packet
            pageSegments += segments
            samples += FRAME_SAMPLES
        }
        flush(last = true)

        val out = ByteArray(pages.sumOf { it.size })
        var offset = 0
        pages.forEach { page ->
            page.copyInto(out, offset)
            offset += page.size
        }
        return out
    }

    private fun opusHead(): ByteArray = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("OpusHead".toByteArray(Charsets.US_ASCII))
        put(1)
        put(CHANNELS.toByte())
        putShort(PRE_SKIP.toShort())
        putInt(SAMPLE_RATE)
        putShort(0)
        put(0)
    }.array()

    private fun opusTags(): ByteArray {
        val vendor = VENDOR.toByteArray(Charsets.US_ASCII)
        return ByteBuffer.allocate(8 + 4 + vendor.size + 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("OpusTags".toByteArray(Charsets.US_ASCII))
            putInt(vendor.size)
            put(vendor)
            putInt(0)
        }.array()
    }
}

/**
 * Turns a stream of 16-bit mono PCM into the packets [OggOpus] builds a file from. PCM
 * arrives in whatever chunks the microphone hands over; it is cut into 20 ms frames here,
 * and the last, partial frame is padded with silence, as the original does.
 */
class OggOpusEncoder : AutoCloseable {
    private val handle = NativeOpus.encoderCreate(
        OggOpus.SAMPLE_RATE,
        OggOpus.CHANNELS,
        OggOpus.APPLICATION_AUDIO,
    )
    private val frame = ShortArray(OggOpus.FRAME_SAMPLES)
    private var filled = 0
    private val packet = ByteArray(MAX_PACKET)
    private val packets = ArrayList<ByteArray>()
    private var closed = false

    /** Samples fed so far — the recording's true length. */
    var totalSamples: Long = 0
        private set

    /** The encoder's own delay; the header hardcodes it, so a mismatch must be visible. */
    val lookahead: Int get() = NativeOpus.lookahead(handle)

    fun write(pcm: ShortArray, count: Int = pcm.size) {
        check(!closed) { "the encoder is closed" }
        var offset = 0
        while (offset < count) {
            val take = minOf(count - offset, frame.size - filled)
            pcm.copyInto(frame, filled, offset, offset + take)
            filled += take
            offset += take
            if (filled == frame.size) encodeFrame()
        }
        totalSamples += count
    }

    /** Pads what is left, and answers the finished file. The encoder cannot be used again. */
    fun finish(): ByteArray {
        check(!closed) { "the encoder is closed" }
        if (filled > 0) {
            frame.fill(0, filled)
            encodeFrame()
        }
        val file = OggOpus.build(packets, totalSamples)
        close()
        return file
    }

    private fun encodeFrame() {
        val length = NativeOpus.encode(handle, frame, frame.size, packet)
        packets += packet.copyOf(length)
        filled = 0
    }

    override fun close() {
        if (closed) return
        closed = true
        NativeOpus.encoderDestroy(handle)
    }

    private companion object {
        /** libopus recommends 4000 bytes as a safe upper bound for one packet. */
        const val MAX_PACKET = 4000
    }
}
