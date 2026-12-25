package pw.komet.app.frontend.chats.chat.attach.video

import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.crop.CropGeometry
import pw.komet.app.data.media.crop.CropState
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.video.VideoCrop
import pw.komet.app.data.media.video.VideoExportSpec
import pw.komet.app.data.media.video.VideoInfo
import pw.komet.app.data.media.video.VideoSize
import java.io.File

@RunWith(RobolectricTestRunner::class)
class SheetVideoEditsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val transcoding = FakeTranscoding()
    private val edits = SheetVideoEdits(transcoding)
    private val clip = video(1)
    private val other = video(2)

    @Test
    fun anUntouchedVideoIsSentAsItIs() = runBlocking {
        edits.update(clip, VideoEdit().withSource(10_000L))

        assertTrue(edits.exportAll(listOf(clip)) {})
        assertTrue(transcoding.specs.isEmpty())
        assertEquals(clip, edits.sent(clip))
    }

    @Test
    fun anEditedVideoIsWrittenOnceAndSentAsItsExport() = runBlocking {
        edits.update(clip, VideoEdit(startMs = 1_000L, endMs = 4_000L, sourceDurationMs = 10_000L, muted = true))

        assertTrue(edits.exportAll(listOf(clip)) {})
        assertTrue(edits.exportAll(listOf(clip)) {})

        val spec = transcoding.specs.single()
        assertEquals(VideoExportSpec(1_000L, 4_000L, true, VideoSize(1920, 1080), 5_598_720), spec)
        val sent = edits.sent(clip)
        assertEquals("file", sent.uri.scheme)
        assertEquals(clip.uri, sent.editedFrom)
    }

    @Test
    fun theCropTurnAndColourReachTheExport() = runBlocking {
        val fitted = CropGeometry(1920f, 1080f, quarterTurns = 1).fittedRect(1000f, 1000f)
        val turned = VideoCrop(
            CropState(quarterTurns = 1, cropNorm = fitted.normalized(1000f, 1000f)),
            viewportWidth = 1000f,
            viewportHeight = 1000f,
        )
        edits.update(clip, VideoEdit(sourceDurationMs = 10_000L, endMs = 10_000L, crop = turned, adjust = ColorAdjust(warmth = 1f)))

        assertTrue(edits.exportAll(listOf(clip)) {})

        val spec = transcoding.specs.single()
        assertEquals(90f, spec.rotationDegrees, 0.01f)
        assertEquals(25f / 255f, spec.colorMatrix!![12], 0.0001f)
        assertEquals(VideoSize(1080, 1920), spec.output)
        assertEquals(null, spec.deviceCrop)
    }

    @Test
    fun aChangedEditIsWrittenAgainAndTheOldFileGoes() = runBlocking {
        edits.update(clip, VideoEdit(startMs = 1_000L, endMs = 4_000L, sourceDurationMs = 10_000L))
        edits.exportAll(listOf(clip)) {}
        val first = File(edits.sent(clip).uri.path!!)

        edits.update(clip, VideoEdit(startMs = 2_000L, endMs = 4_000L, sourceDurationMs = 10_000L))
        edits.exportAll(listOf(clip)) {}

        assertEquals(2, transcoding.specs.size)
        assertFalse(first.exists())
    }

    @Test
    fun aFailureStopsTheSendAndKeepsWhatWasDone() = runBlocking {
        edits.update(clip, VideoEdit(startMs = 1_000L, endMs = 4_000L, sourceDurationMs = 10_000L))
        edits.update(other, VideoEdit(muted = true, endMs = 3_000L, sourceDurationMs = 3_000L))
        transcoding.failing += other.uri

        assertFalse(edits.exportAll(listOf(clip, other)) {})
        transcoding.failing.clear()
        assertTrue(edits.exportAll(listOf(clip, other)) {})

        assertEquals(listOf(clip.uri, other.uri, other.uri), transcoding.sources)
    }

    @Test
    fun anExportThatIsNotSentIsDeletedWithTheSheet() = runBlocking {
        edits.update(clip, VideoEdit(muted = true, endMs = 3_000L, sourceDurationMs = 3_000L))
        edits.update(other, VideoEdit(muted = true, endMs = 3_000L, sourceDurationMs = 3_000L))
        edits.exportAll(listOf(clip, other)) {}
        val sent = File(edits.sent(clip).uri.path!!)
        val dropped = File(edits.sent(other).uri.path!!)

        edits.close(handedOver = setOf(clip.id))

        assertTrue(sent.exists())
        assertFalse(dropped.exists())
    }

    private fun video(id: Long) = GalleryItem(
        id = id,
        uri = Uri.parse("content://media/external/video/media/$id"),
        isVideo = true,
        durationMs = 10_000L,
        width = 1920,
        height = 1080,
    )

    private inner class FakeTranscoding : VideoTranscoding {
        val specs = mutableListOf<VideoExportSpec>()
        val sources = mutableListOf<Uri>()
        val failing = mutableSetOf<Uri>()

        override suspend fun info(source: Uri) = VideoInfo(1920, 1080, 10_000L, 30f, hasAudio = true)

        override suspend fun overlay(edit: VideoEdit, output: VideoSize) = null

        override suspend fun export(
            source: Uri,
            target: File,
            spec: VideoExportSpec,
            onProgress: (Float) -> Unit,
        ): Boolean {
            sources += source
            if (source in failing) return false
            specs += spec
            target.writeBytes(byteArrayOf(1))
            return true
        }

        override fun newTarget(): File = folder.newFile()
    }
}
