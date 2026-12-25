package pw.komet.app.data.media

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PickedMediaStoreFileTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val outbox = File(context.cacheDir, "outbox-media")

    @Before
    fun setUp() {
        outbox.deleteRecursively()
    }

    @Test
    fun aPickKeepsItsGalleryName() {
        assertEquals("IMG_0042.HEIC", PickedMediaStore.fileNameFor("IMG_0042.HEIC", edited = false, video = false))
    }

    @Test
    fun anEditIsNamedAsTheJpegItIs() {
        assertEquals("IMG_0042.jpg", PickedMediaStore.fileNameFor("IMG_0042.HEIC", edited = true, video = false))
        assertEquals("scan.jpg", PickedMediaStore.fileNameFor("scan", edited = true, video = false))
    }

    @Test
    fun aNamelessPickFallsBackByKind() {
        assertEquals("photo.jpg", PickedMediaStore.fileNameFor(null, edited = false, video = false))
        assertEquals("video.mp4", PickedMediaStore.fileNameFor("  ", edited = false, video = true))
    }

    @Test
    fun anEditWaitingInTheOutboxIsTakenOverAsAFile() {
        val edit = PickedMediaStore.newEditedPhoto(context).apply { writeBytes(ByteArray(10) { 7 }) }
        val pick = item(Uri.fromFile(edit), editedFrom = Uri.parse("content://media/external/images/media/42"))

        val staged = runBlocking { PickedMediaStore.stageAsFile(context, pick) }!!

        assertEquals(PendingAttachmentKind.FILE, staged.kind)
        assertEquals(Uri.fromFile(edit).toString(), staged.uri)
        assertEquals(10L, staged.size)
        assertEquals("photo.jpg", staged.name)
    }

    @Test
    fun aFileFromElsewhereIsCopiedAsItIs() {
        val original = File(context.filesDir, "original.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

        val staged = runBlocking { PickedMediaStore.stageAsFile(context, item(Uri.fromFile(original))) }!!
        val copy = File(Uri.parse(staged.uri).path!!)

        assertNotEquals(original.path, copy.path)
        assertTrue(copy.readBytes().contentEquals(byteArrayOf(1, 2, 3, 4)))
        assertTrue(original.exists())
        assertEquals(PendingAttachmentKind.FILE, staged.kind)
    }

    private fun item(uri: Uri, editedFrom: Uri? = null) = GalleryItem(
        id = 1L,
        uri = uri,
        isVideo = false,
        durationMs = 0L,
        width = 0,
        height = 0,
        editedFrom = editedFrom,
    )
}
