package pw.komet.app.backend.sdk

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import pw.komet.app.data.crypto.SecretStorage

class SdkSessionStoreTest {
    private val directory: File = Files.createTempDirectory("sdk-session").toFile()
    private val file = File(directory, "session/active.bin")
    private val secrets = object : SecretStorage {
        override fun wrap(secret: String) = "W" + secret.reversed()

        override fun unwrap(stored: String) = stored.takeIf { it.startsWith("W") }?.drop(1)?.reversed()
    }

    @Test
    fun aRecordIsKeptWrappedAndSurvivesANewStore() {
        val record = """{"token":"secret"}""".toByteArray()
        assertNull(SdkSessionStore(file, secrets).load())
        assertTrue(SdkSessionStore(file, secrets).compareAndSave(0, record))

        assertFalse(file.readText().contains("secret"))
        assertArrayEquals(record, SdkSessionStore(file, secrets).load())
    }

    @Test
    fun aStaleRevisionIsRefusedAndTheNextOneTaken() {
        val store = SdkSessionStore(file, secrets)
        assertTrue(store.compareAndSave(0, byteArrayOf(1)))
        assertFalse(store.compareAndSave(0, byteArrayOf(2)))
        assertTrue(store.compareAndSave(1, byteArrayOf(3)))

        assertArrayEquals(byteArrayOf(3), store.load())
    }

    @Test
    fun clearingLeavesNothingAndStartsOver() {
        val store = SdkSessionStore(file, secrets)
        store.compareAndSave(0, byteArrayOf(1))
        store.clear()
        store.clear()

        assertFalse(file.exists())
        assertTrue(store.compareAndSave(0, byteArrayOf(2)))
    }

    @Test
    fun aRecordThatCannotBeReadFailsInsteadOfLookingAbsent() {
        file.parentFile!!.mkdirs()
        file.writeText("1\nnot-wrapped")
        assertThrows(IOException::class.java) { SdkSessionStore(file, secrets).load() }

        file.writeText("garbage")
        assertThrows(IOException::class.java) { SdkSessionStore(file, secrets).load() }
    }
}
