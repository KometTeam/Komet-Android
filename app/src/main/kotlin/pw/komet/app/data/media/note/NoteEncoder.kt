package pw.komet.app.data.media.note

import android.Manifest
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import android.view.Surface
import androidx.annotation.RequiresPermission
import java.io.File
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * H.264 and AAC into an MP4, which is what MediaRecorder would do, except for the one thing
 * MediaRecorder cannot be told: the colour range. Some encoders default to full range and flag
 * it in the stream (`yuvj420p`), and the server's validator turns exactly those notes down with
 * `VIDEO_VALIDATION_FAILED` — checked against the live server, where the same frames re-encoded
 * in limited BT.709 went through. The official client records through CameraX, which is this
 * same MediaCodec-and-muxer pipeline.
 *
 * The picture arrives on [surface] from the GL thread; the sound is captured here. Each
 * encoder is drained on a thread of its own, and the muxer starts once both have described
 * their output — samples that come earlier wait in memory.
 */
internal class NoteEncoder(
    target: File,
    private val edge: Int,
    private val fps: Int,
    private val bitrate: Int,
    private val level: Int,
) {
    private val video = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val audio = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val surface: Surface

    private val lock = Any()
    private var videoTrack = -1
    private var audioTrack = -1
    private var muxing = false
    private var wroteVideo = false
    private val waiting = ArrayList<Sample>()

    private var capture: AudioRecord? = null
    private var videoDrain: Thread? = null
    private var audioLoop: Thread? = null

    @Volatile private var capturing = false
    @Volatile private var failed = false

    init {
        configureVideo()
        surface = video.createInputSurface()
        audio.configure(audioFormat(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    }

    @SuppressLint("MissingPermission")
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start() {
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val microphone = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minimum * 2, PCM_CHUNK * 4),
        )
        capture = microphone
        check(microphone.state == AudioRecord.STATE_INITIALIZED) { "the microphone did not open" }
        video.start()
        audio.start()
        microphone.startRecording()
        capturing = true
        videoDrain = thread(name = "note-video") { guarded { drainVideo() } }
        audioLoop = thread(name = "note-audio") { guarded { encodeAudio(microphone) } }
    }

    /** Ends both streams and closes the file; false when it holds no usable picture. */
    fun stop(): Boolean {
        capturing = false
        runCatching { video.signalEndOfInputStream() }
        audioLoop?.join(JOIN_MILLIS)
        videoDrain?.join(JOIN_MILLIS)
        val finished = synchronized(lock) {
            muxing && wroteVideo && !failed && runCatching { muxer.stop() }
                .onFailure { Log.w(TAG, "muxer did not stop", it) }
                .isSuccess
        }
        release()
        return finished
    }

    fun release() {
        capturing = false
        runCatching { capture?.stop() }
        runCatching { capture?.release() }
        capture = null
        runCatching { video.stop() }
        runCatching { video.release() }
        runCatching { audio.stop() }
        runCatching { audio.release() }
        runCatching { surface.release() }
        runCatching { muxer.release() }
    }

    private fun configureVideo() {
        val format = videoFormat()
        val profiled = videoFormat().apply {
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
            setInteger(MediaFormat.KEY_LEVEL, level)
        }
        try {
            video.configure(profiled, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (refused: Exception) {
            Log.w(TAG, "the encoder refused High profile", refused)
            video.reset()
            video.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
    }

    private fun videoFormat(): MediaFormat =
        MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, edge, edge).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
        }

    private fun audioFormat(): MediaFormat =
        MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PCM_CHUNK * 2)
        }

    private fun drainVideo() {
        val info = MediaCodec.BufferInfo()
        var quietSince = 0L
        while (true) {
            val index = video.dequeueOutputBuffer(info, DEQUEUE_MICROS)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> addTrack(video.outputFormat, isVideo = true)
                index >= 0 -> {
                    quietSince = 0L
                    val ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        write(isVideo = true, checkNotNull(video.getOutputBuffer(index)), info)
                    }
                    video.releaseOutputBuffer(index, false)
                    if (ended) return
                }
                !capturing -> {
                    val now = System.nanoTime()
                    if (quietSince == 0L) quietSince = now
                    if (now - quietSince > END_WAIT_NANOS) return
                }
            }
        }
    }

    private fun encodeAudio(microphone: AudioRecord) {
        val pcm = ByteArray(PCM_CHUNK * 2)
        val info = MediaCodec.BufferInfo()
        var startMicros = -1L
        var samples = 0L
        var endQueued = false
        while (true) {
            if (!endQueued) {
                val input = audio.dequeueInputBuffer(DEQUEUE_MICROS)
                if (input >= 0) {
                    val read = if (capturing) microphone.read(pcm, 0, pcm.size) else 0
                    val buffer = checkNotNull(audio.getInputBuffer(input))
                    buffer.clear()
                    if (read > 0) {
                        if (startMicros < 0) startMicros = System.nanoTime() / 1000 - micros(read / 2L)
                        buffer.put(pcm, 0, read)
                        audio.queueInputBuffer(input, 0, read, startMicros + micros(samples), 0)
                        samples += read / 2
                    } else if (!capturing) {
                        val end = if (startMicros < 0) 0L else startMicros + micros(samples)
                        audio.queueInputBuffer(input, 0, 0, end, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        endQueued = true
                    } else {
                        audio.queueInputBuffer(input, 0, 0, maxOf(0L, startMicros + micros(samples)), 0)
                    }
                }
            }
            while (true) {
                val output = audio.dequeueOutputBuffer(info, 0)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    addTrack(audio.outputFormat, isVideo = false)
                    continue
                }
                if (output < 0) break
                val ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                    write(isVideo = false, checkNotNull(audio.getOutputBuffer(output)), info)
                }
                audio.releaseOutputBuffer(output, false)
                if (ended) return
            }
        }
    }

    private fun addTrack(format: MediaFormat, isVideo: Boolean) = synchronized(lock) {
        if (isVideo) videoTrack = muxer.addTrack(format) else audioTrack = muxer.addTrack(format)
        if (videoTrack < 0 || audioTrack < 0) return@synchronized
        muxer.start()
        muxing = true
        waiting.forEach { sample -> writeLocked(sample.isVideo, sample.data, sample.info) }
        waiting.clear()
    }

    private fun write(isVideo: Boolean, buffer: ByteBuffer, info: MediaCodec.BufferInfo) = synchronized(lock) {
        buffer.position(info.offset)
        buffer.limit(info.offset + info.size)
        if (muxing) {
            writeLocked(isVideo, buffer, info)
            return@synchronized
        }
        val copy = ByteBuffer.allocate(info.size).put(buffer).apply { flip() }
        val kept = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
        waiting += Sample(isVideo, copy, kept)
    }

    private fun writeLocked(isVideo: Boolean, buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        muxer.writeSampleData(if (isVideo) videoTrack else audioTrack, buffer, info)
        if (isVideo) wroteVideo = true
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (error: Exception) {
            Log.w(TAG, "note encoding failed", error)
            failed = true
        }
    }

    private fun micros(samples: Long): Long = samples * 1_000_000L / SAMPLE_RATE

    private class Sample(val isVideo: Boolean, val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    private companion object {
        const val TAG = "NoteEncoder"
        const val SAMPLE_RATE = 48_000
        const val AUDIO_BITRATE = 96_000
        const val PCM_CHUNK = 1024
        const val DEQUEUE_MICROS = 10_000L
        const val JOIN_MILLIS = 3_000L
        const val END_WAIT_NANOS = 2_000_000_000L
    }
}
