package pw.komet.app.data.stories

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoryExportTest {
    @get:Rule val folder = TemporaryFolder()
    private val photo = Story(42, StoryOwner(9), media = StoryMedia.Photo("https://example.org/photo", 1, 1, null))

    @Test
    fun forbiddenAndUnsupportedStoriesNeverReachTheDownloader() = runTest {
        val restricted = photo.copy(settings = Story.SAVING_OFF or Story.REPLIES_OFF)
        for (story in listOf(restricted, restricted.copy(owner = StoryOwner(7, 2)), Story(42, StoryOwner(7)))) {
            assertFalse(story.canSave(7))
            assertFalse(exportStory(story, 7, folder.root, { _, _, _ -> error("download") }, { _, _ -> error("cache") }, { error("gallery") }))
        }
    }

    @Test
    fun onlyTheSignedInUserCanExportTheirOwnRestrictedStoryFromCache() = runTest {
        val own = photo.copy(owner = StoryOwner(7), settings = Story.SAVING_OFF)
        assertTrue(own.canSave(7))
        val saved = exportStory(own, 7, folder.root, { _, _, _ -> error("download") }, { url, file ->
            assertEquals("https://example.org/photo", url)
            file.writeText("cached")
            true
        }) { it.readText() == "cached" }
        assertTrue(saved)
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test
    fun aVisitorsDownloadUsesTheExactOwnerAndANewPathEvenWithoutAPlaybackUrl() = runTest {
        val video = Story(81, StoryOwner(-12, 2), media = StoryMedia.Video(null, null, 0, 1, 1, null))
        val paths = mutableSetOf<String>()
        for (story in listOf(photo, video)) {
            assertTrue(story.canSave(7))
            val saved = exportStory(story, 7, folder.root, { owner, id, path ->
                assertEquals(story.owner, owner)
                assertEquals(story.id, id)
                assertTrue(paths.add(path))
                val target = File(path)
                assertFalse(target.exists())
                target.writeText("complete")
                target.length()
            }, { _, _ -> error("visitor cache") }) { it.readText() == "complete" }
            assertTrue(saved)
            assertTrue(folder.root.listFiles()!!.isEmpty())
        }
    }

    @Test
    fun anEmptyOrMismatchedReceiptCannotPublishAPartialFile() = runTest {
        for (size in listOf(0, 3)) {
            val saved = exportStory(photo, 7, folder.root, { _, _, path ->
                File(path).writeBytes(ByteArray(size))
                size.toLong() * 2
            }, { _, _ -> error("visitor cache") }) { error("gallery") }
            assertFalse(saved)
            assertTrue(folder.root.listFiles()!!.isEmpty())
        }
    }

    @Test
    fun aRefusedDownloadDoesNotFallBackToTheDisplayedPhoto() = runTest {
        val failure = IOException()
        try {
            exportStory(photo, 7, folder.root, { _, _, path ->
                File(path).writeText("partial")
                throw failure
            }, { _, _ -> error("visitor cache") }) { error("gallery") }
            error("expected failure")
        } catch (error: IOException) {
            assertEquals(failure, error)
        }
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test
    fun aGalleryRefusalReleasesTheDownloadedFile() = runTest {
        val saved = exportStory(photo, 7, folder.root, { _, _, path ->
            File(path).writeText("complete")
            File(path).length()
        }, { _, _ -> error("visitor cache") }) { false }
        assertFalse(saved)
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test
    fun cancellationReachesTheTransferAndReleasesItsFile() = runTest {
        val started = CompletableDeferred<Unit>()
        val job = launch {
            exportStory(photo, 7, folder.root, { _, _, path ->
                File(path).writeText("partial")
                started.complete(Unit)
                awaitCancellation()
            }, { _, _ -> error("visitor cache") }) { error("gallery") }
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }
}
