package pw.komet.app.data.media

import android.content.Context
import android.graphics.Bitmap
import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Rendered frames of looping animations, kept on disk as Telegram's `BitmapsCache` keeps them:
 * the first loop of an animation is rendered and written frame by frame, every later loop —
 * in this session or the next — reads the frames back instead of rendering them. Reading a
 * frame is inflating a few dozen kilobytes; rendering it was evaluating and rasterising the
 * whole vector tree.
 *
 * A file is the frames, each deflated on its own, followed by their offsets and a footer
 * (width, height, count, where the offsets start, a magic number). It is written under a
 * `.part` name and renamed only once whole, so a file that exists is complete. The directory
 * counts as stickers in Settings → Storage and is trimmed with the other caches.
 */
object LottieFrameCache {
    const val DIRECTORY = "lottie_frames"
    private const val MAGIC = 0x4b4c4631
    private const val FOOTER = 4 * 4 + 8
    private const val PART = ".part"

    @Volatile private var directory: File? = null

    fun install(context: Context) {
        directory = File(context.cacheDir, DIRECTORY)
    }

    /** The file for [key] at this size and rate, or null before [install]. */
    fun fileFor(key: String, width: Int, height: Int, fps: Int): File? {
        val dir = directory ?: return null
        val digest = MessageDigest.getInstance("SHA-1").digest("$key|$width|$height|$fps".toByteArray())
        return File(dir, digest.joinToString("") { "%02x".format(it) } + ".frames")
    }

    fun open(file: File, width: Int, height: Int, count: Int): Reader? {
        if (!file.isFile) return null
        val reader = runCatching { Reader(file) }.getOrNull()
        if (reader == null || reader.width != width || reader.height != height || reader.count != count) {
            reader?.close()
            file.delete()
            return null
        }
        file.setLastModified(System.currentTimeMillis())
        return reader
    }

    fun writer(file: File, width: Int, height: Int): Writer? = runCatching {
        file.parentFile?.mkdirs()
        Writer(file, width, height)
    }.getOrNull()

    class Reader(file: File) : Closeable {
        private val input = RandomAccessFile(file, "r")
        val width: Int
        val height: Int
        val count: Int
        private val offsets: LongArray
        private val inflater = Inflater(true)
        private var compressed = ByteArray(0)
        private val pixels: ByteBuffer

        init {
            val length = input.length()
            check(length > FOOTER)
            input.seek(length - FOOTER)
            width = input.readInt()
            height = input.readInt()
            count = input.readInt()
            val table = input.readLong()
            check(input.readInt() == MAGIC && count > 0 && width > 0 && height > 0)
            input.seek(table)
            offsets = LongArray(count + 1) { input.readLong() }
            pixels = ByteBuffer.allocate(width * height * 4)
        }

        /** Fills [bitmap] with frame [index]; false when the file let it down. */
        fun read(index: Int, bitmap: Bitmap): Boolean = runCatching {
            val start = offsets[index]
            val size = (offsets[index + 1] - start).toInt()
            if (compressed.size < size) compressed = ByteArray(size)
            input.seek(start)
            input.readFully(compressed, 0, size)
            inflater.reset()
            inflater.setInput(compressed, 0, size)
            pixels.clear()
            val array = pixels.array()
            var produced = 0
            while (produced < array.size && !inflater.finished()) {
                val n = inflater.inflate(array, produced, array.size - produced)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                produced += n
            }
            check(produced == array.size)
            pixels.position(0)
            bitmap.copyPixelsFromBuffer(pixels)
            true
        }.getOrDefault(false)

        override fun close() {
            inflater.end()
            runCatching { input.close() }
        }
    }

    class Writer(private val target: File, private val width: Int, private val height: Int) {
        private val part = File(target.parentFile, target.name + PART + System.nanoTime())
        private val output = DataOutputStream(FileOutputStream(part).buffered())
        private val deflater = Deflater(Deflater.BEST_SPEED, true)
        private val pixels = ByteBuffer.allocate(width * height * 4)
        private var chunk = ByteArray(width * height * 4 + 64)
        private val offsets = ArrayList<Long>()
        private var written = 0L

        fun append(bitmap: Bitmap) {
            pixels.clear()
            bitmap.copyPixelsToBuffer(pixels)
            deflater.reset()
            deflater.setInput(pixels.array(), 0, pixels.position())
            deflater.finish()
            offsets += written
            while (!deflater.finished()) {
                val n = deflater.deflate(chunk)
                output.write(chunk, 0, n)
                written += n
            }
        }

        /** Writes the index and puts the file in place; false if it could not. */
        fun finish(): Boolean = runCatching {
            val table = written
            offsets.forEach(output::writeLong)
            output.writeLong(written)
            output.writeInt(width)
            output.writeInt(height)
            output.writeInt(offsets.size)
            output.writeLong(table)
            output.writeInt(MAGIC)
            output.close()
            deflater.end()
            check(part.renameTo(target))
            true
        }.getOrElse {
            abort()
            false
        }

        fun abort() {
            runCatching { output.close() }
            deflater.end()
            part.delete()
        }
    }
}
