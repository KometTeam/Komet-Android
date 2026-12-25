package pw.komet.app.data.media

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AesFlushingCipher
import java.nio.file.Files
import javax.crypto.Cipher
import kotlin.random.Random
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(UnstableApi::class)
class MediaCipherTest {
    private val key = Random(7).nextBytes(32)
    private val root = Files.createTempDirectory("media-cipher").toOkioPath()

    @Test
    fun anEntryIsStoredEncryptedAndReadBackWhole() {
        val encrypted = EncryptedFileSystem(FileSystem.SYSTEM, key)
        val data = Random(1).nextBytes(100_000)
        val entry = root / "abc.1"
        encrypted.write(entry) { write(data) }
        val stored = FileSystem.SYSTEM.read(entry) { readByteArray() }
        assertEquals(data.size + 16, stored.size)
        assertFalse(stored.copyOfRange(16, 1016).contentEquals(data.copyOfRange(0, 1000)))
        assertArrayEquals(data, encrypted.read(entry) { readByteArray() })
    }

    @Test
    fun twoWritesOfOneEntryNeverShareAKeystream() {
        val encrypted = EncryptedFileSystem(FileSystem.SYSTEM, key)
        val data = ByteArray(64)
        encrypted.write(root / "a.1") { write(data) }
        encrypted.write(root / "b.1") { write(data) }
        val a = FileSystem.SYSTEM.read(root / "a.1") { readByteArray() }
        val b = FileSystem.SYSTEM.read(root / "b.1") { readByteArray() }
        assertFalse(a.contentEquals(b))
    }

    @Test
    fun theJournalStaysPlainAndCanBeAppendedTo() {
        val encrypted = EncryptedFileSystem(FileSystem.SYSTEM, key)
        encrypted.write(root / "journal") { writeUtf8("libcore.io.DiskLruCache\n") }
        encrypted.appendingSink(root / "journal").buffer().use { it.writeUtf8("CLEAN abc 10 20\n") }
        assertEquals("libcore.io.DiskLruCache\nCLEAN abc 10 20\n", FileSystem.SYSTEM.read(root / "journal") { readUtf8() })
    }

    @Test
    fun aDownloadedFileDecryptsFromAnyOffset() {
        val data = Random(2).nextBytes(10_000)
        val stored = data.copyOf()
        val writer = AesFlushingCipher(Cipher.ENCRYPT_MODE, key, "voice:5", 0L)
        var at = 0
        listOf(1, 15, 333, 4096, 5555).forEach { size ->
            val n = minOf(size, stored.size - at)
            writer.updateInPlace(stored, at, n)
            at += n
        }
        assertFalse(stored.contentEquals(data))
        val offset = 4099L
        val tail = stored.copyOfRange(offset.toInt(), stored.size)
        AesFlushingCipher(Cipher.DECRYPT_MODE, key, "voice:5", offset).updateInPlace(tail, 0, tail.size)
        assertArrayEquals(data.copyOfRange(offset.toInt(), data.size), tail)
    }
}
