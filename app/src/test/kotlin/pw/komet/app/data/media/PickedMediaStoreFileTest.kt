package pw.komet.app.data.media

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals("clip.mp4", PickedMediaStore.fileNameFor("clip.mov", edited = true, video = true))
    }

    @Test
    fun commentEditsWithTheSameNameKeepDistinctFilesUntilTheAlbumIsReleased() = runBlocking {
        val first = PickedMediaStore.newShot(context).apply { writeText("first") }
        val second = PickedMediaStore.newEditedPhoto(context).apply { writeText("second") }
        val video = PickedMediaStore.newEditedVideo(context).apply { writeText("video") }
        val items = listOf(
            PickedMediaStore.commentGallery(item(Uri.fromFile(first)), asFile = true),
            PickedMediaStore.commentGallery(item(Uri.fromFile(second)), asFile = true),
            PickedMediaStore.commentGallery(item(Uri.fromFile(video)).copy(isVideo = true), asFile = false),
        )
        val uploads = PickedMediaStore.withCommentUpload(context, items) { paths ->
            assertEquals(listOf(CommentMedia.Kind.File, CommentMedia.Kind.File, CommentMedia.Kind.Video), paths.map { it.first })
            paths.map { File(it.second) }.also { files ->
                assertEquals(listOf("first", "second", "video"), files.map { it.readText() })
                assertEquals(listOf("photo.jpg", "photo.jpg", "video.mp4"), files.map { it.name })
            }
        }
        assertTrue(uploads.none { it.exists() })
        assertTrue(first.exists() && second.exists() && video.exists())
        PickedMediaStore.releaseCommentMedia(items)
        assertFalse(first.exists() || second.exists() || video.exists())
    }

    @Test
    fun aCommentRejectsAFileOutsideTheSheetAndCleansUpPartialPreparation() = runBlocking {
        val first = PickedMediaStore.newEditedVideo(context).apply { writeText("clip") }
        val external = File(context.filesDir, "other.txt").apply { writeText("other") }
        val items = listOf(first, external).map { PickedMediaStore.commentGallery(item(Uri.fromFile(it)), asFile = true) }
        try {
            PickedMediaStore.withCommentUpload(context, items) { error("unexpected send") }
        } catch (_: MediaException.Unreadable) {
            assertTrue(File(context.cacheDir, "uploads").listFiles().orEmpty().none { it.name.startsWith("comment_") })
        } finally {
            PickedMediaStore.releaseCommentMedia(items)
        }
        assertFalse(first.exists())
        assertTrue(external.exists())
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
