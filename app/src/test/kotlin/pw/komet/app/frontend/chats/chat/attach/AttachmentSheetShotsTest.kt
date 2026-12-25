package pw.komet.app.frontend.chats.chat.attach

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.GallerySource
import pw.komet.app.data.media.crop.CropState
import pw.komet.app.frontend.chats.chat.attach.video.DeviceVideoTranscoding
import pw.komet.app.frontend.chats.chat.attach.video.SheetVideoEdits
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AttachmentSheetShotsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val outbox = File(context.cacheDir, "outbox-media")
    private lateinit var state: AttachmentSheetState

    @Before
    fun setUp() {
        outbox.deleteRecursively()
        state = AttachmentSheetState(
            GallerySource(context),
            CoroutineScope(Dispatchers.Unconfined),
            SheetVideoEdits(DeviceVideoTranscoding(context)),
        )
    }

    @Test
    fun aTakenShotLeadsTheGridAndIsHandedBack() {
        val first = shoot()
        val second = shoot()

        assertEquals(listOf(second, first), state.visible)
        assertTrue(state.selected.isEmpty())
        assertEquals("file", first.uri.scheme)
    }

    @Test
    fun sendingFromThePreviewFallsBackToWhatItWasOpenedOn() {
        val shot = shoot()

        assertEquals(listOf(shot), state.handOver(fallback = shot))

        state.close()
        assertTrue(File(shot.uri.path!!).exists())
    }

    @Test
    fun whatTheEditorWroteIsWhatIsSent() {
        val shot = shoot()
        val cropped = File(outbox, "cropped.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        state.applyCrop(shot, cropped, CropState())

        assertEquals(listOf(Uri.fromFile(cropped)), state.handOver(fallback = shot).map { it.uri })
        assertEquals(Uri.fromFile(cropped), state.visible.single().uri)
        assertEquals(shot.uri, state.cropSource(shot))
        assertEquals(shot.uri, state.visible.single().editedFrom)
    }

    @Test
    fun aDrawingBecomesWhatTheNextCropStartsFrom() {
        val shot = shoot()
        val cropped = edited("cropped.jpg")
        state.applyCrop(shot, cropped, CropState(quarterTurns = 1))
        val drawn = edited("drawn.jpg")

        state.applyBaked(shot, drawn)

        assertEquals(Uri.fromFile(drawn), state.cropSource(shot))
        assertNull(state.cropOf(shot))
        assertEquals(Uri.fromFile(drawn), state.visible.single().uri)
        assertFalse(cropped.exists())
    }

    @Test
    fun aCropOverADrawingKeepsTheDrawingToCropFrom() {
        val shot = shoot()
        val drawn = edited("drawn.jpg")
        state.applyBaked(shot, drawn)
        val cropped = edited("cropped.jpg")

        state.applyCrop(shot, cropped, CropState(straightenDeg = 3f))

        assertTrue(drawn.exists())
        assertEquals(Uri.fromFile(drawn), state.cropSource(shot))
        assertEquals(Uri.fromFile(cropped), state.visible.single().uri)

        val recropped = edited("recropped.jpg")
        state.applyCrop(shot, recropped, CropState(straightenDeg = 5f))

        assertFalse(cropped.exists())
        assertTrue(drawn.exists())
    }

    @Test
    fun anEditedShotLeavesOnlyItsEditBehind() {
        val shot = shoot()
        val drawn = edited("drawn.jpg")
        state.applyBaked(shot, drawn)
        val cropped = edited("cropped.jpg")
        state.applyCrop(shot, cropped, CropState(quarterTurns = 2))

        assertEquals(listOf(Uri.fromFile(cropped)), state.handOver(fallback = shot).map { it.uri })
        state.close()

        assertTrue(cropped.exists())
        assertFalse(drawn.exists())
        assertFalse(File(shot.uri.path!!).exists())
    }

    @Test
    fun anEditThatIsNeverSentIsDeletedOnClose() {
        val shot = shoot()
        val cropped = File(outbox, "abandoned.jpg").apply { writeBytes(byteArrayOf(7)) }
        state.applyCrop(shot, cropped, CropState())

        state.close()

        assertFalse(cropped.exists())
    }

    @Test
    fun aCancelledShotLeavesNothingBehind() {
        state.beginShot(context)
        state.finishShot(taken = false)

        assertTrue(state.visible.isEmpty())
        assertTrue(outbox.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun anEmptyFileIsNotAShot() {
        state.beginShot(context)
        state.finishShot(taken = true)

        assertTrue(state.visible.isEmpty())
        assertTrue(outbox.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun closingDeletesOnlyTheShotsThatWereNotSent() {
        val sent = shoot()
        val kept = shoot()
        state.toggle(sent)
        assertEquals(listOf(sent), state.handOver())
        state.close()

        assertTrue(File(sent.uri.path!!).exists())
        assertFalse(File(kept.uri.path!!).exists())
    }

    @Test
    fun aShotStillAwaitingTheCameraIsDeletedOnClose() {
        state.beginShot(context)
        state.close()

        assertTrue(outbox.listFiles().orEmpty().isEmpty())
    }

    private fun edited(name: String): File =
        File(outbox, name).apply { writeBytes(byteArrayOf(9)) }

    private fun shoot(): GalleryItem {
        state.beginShot(context).writeBytes(byteArrayOf(1, 2, 3))
        return state.finishShot(taken = true)!!
    }
}
