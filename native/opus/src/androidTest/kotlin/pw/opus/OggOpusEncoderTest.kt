package pw.opus

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The file must be one the platform itself reads: the header hardcodes the encoder's delay,
 * and a player that disagrees with it clips the start or pads the end of every voice.
 */
@RunWith(AndroidJUnit4::class)
class OggOpusEncoderTest {
    private val sampleCount = OggOpus.SAMPLE_RATE * 5 / 2 + 123

    private fun sine(count: Int = sampleCount) = ShortArray(count) { index ->
        (sin(2 * PI * 440 * index / OggOpus.SAMPLE_RATE) * 16_000).toInt().toShort()
    }

    private fun encode(pcm: ShortArray, chunk: Int): ByteArray = OggOpusEncoder().use { encoder ->
        var offset = 0
        while (offset < pcm.size) {
            val count = minOf(chunk, pcm.size - offset)
            encoder.write(pcm.copyOfRange(offset, offset + count), count)
            offset += count
        }
        encoder.finish()
    }

    private fun fileOf(bytes: ByteArray): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return File.createTempFile("voice", ".ogg", context.cacheDir).apply {
            writeBytes(bytes)
            deleteOnExit()
        }
    }

    @Test
    fun theEncoderDelayIsThePreSkipTheHeaderDeclares() {
        OggOpusEncoder().use { assertEquals(OggOpus.PRE_SKIP, it.lookahead) }
    }

    @Test
    fun theFileDoesNotDependOnHowTheMicrophoneChunkedThePcm() {
        val pcm = sine()

        assertArrayEquals(encode(pcm, pcm.size), encode(pcm, 1_777))
    }

    @Test
    fun thePlatformReadsItAsMonoOpusOfTheRecordedLength() {
        val extractor = MediaExtractor().apply { setDataSource(fileOf(encode(sine(), 3_840)).path) }

        val format = extractor.getTrackFormat(0)
        val expectedUs = sampleCount * 1_000_000L / OggOpus.SAMPLE_RATE
        assertEquals(1, extractor.trackCount)
        assertEquals(MediaFormat.MIMETYPE_AUDIO_OPUS, format.getString(MediaFormat.KEY_MIME))
        assertEquals(1, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
        assertEquals(OggOpus.SAMPLE_RATE, format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
        assertTrue(
            "duration ${format.getLong(MediaFormat.KEY_DURATION)} vs $expectedUs",
            abs(format.getLong(MediaFormat.KEY_DURATION) - expectedUs) <= 20_000,
        )
        extractor.release()
    }

    @Test
    fun thePlatformDecoderGetsTheToneBack() {
        val pcm = sine()
        val decoded = decode(fileOf(encode(pcm, 4_096)))

        assertTrue(
            "decoded ${decoded.size} of ${pcm.size} samples",
            abs(decoded.size - pcm.size) <= OggOpus.FRAME_SAMPLES,
        )
        val middle = decoded.copyOfRange(decoded.size / 4, decoded.size * 3 / 4)
        val expected = rms(pcm.copyOfRange(pcm.size / 4, pcm.size * 3 / 4))
        assertTrue("rms ${rms(middle)} vs $expected", abs(rms(middle) - expected) / expected < 0.1)
    }

    private fun rms(samples: ShortArray): Double =
        sqrt(samples.sumOf { it.toDouble() * it } / samples.size)

    private fun decode(file: File): ShortArray {
        val extractor = MediaExtractor().apply { setDataSource(file.path) }
        val format = extractor.getTrackFormat(0)
        extractor.selectTrack(0)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()
        val out = ArrayList<Short>()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        while (!outputDone) {
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(10_000)
                if (index >= 0) {
                    val buffer = codec.getInputBuffer(index)!!
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, 10_000)
            if (index >= 0) {
                val samples = codec.getOutputBuffer(index)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                repeat(info.size / 2) { out += samples.get() }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
            }
        }
        codec.stop()
        codec.release()
        extractor.release()
        return out.toShortArray()
    }
}
