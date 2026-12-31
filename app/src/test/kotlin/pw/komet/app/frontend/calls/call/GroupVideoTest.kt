package pw.komet.app.frontend.calls.call

import kolibri.sdk.VideoFrameInfoHolder
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.core.calls.VideoSize
import pw.komet.app.core.calls.fillFrame

class GroupVideoTest {
    private val camera = "u7:d0:sCAMERA"
    private val screen = "u7:d0:sSCREEN"
    private val other = "u7:d1:sCAMERA"
    private val pixels = ByteArray(6)

    private fun frame(author: String?) = VideoFrameInfoHolder().apply { fillFrame(6, 2, 2, author) }

    @Test
    fun layoutOmitsUnmeasuredTilesAndCapsEachLargerCopyIndependently() {
        val tiles = listOf(
            camera to VideoSize(160, 90),
            other to VideoSize(135, 240),
            screen to VideoSize(2560, 1440),
            camera to VideoSize(1080, 1920),
            " " to VideoSize(100, 100),
            "hidden" to VideoSize(100, 0),
        )
        val expected = mapOf(
            camera to VideoSize(720, 1280),
            other to VideoSize(135, 240),
            screen to VideoSize(1280, 720),
        )
        assertEquals(expected, groupVideoLayout(tiles))
        assertEquals(expected, groupVideoLayout(tiles.reversed()))
        assertTrue(groupVideoLayout(emptyList()).isEmpty())
    }

    @Test
    fun layoutPrioritizesLargeSourcesThenStableOrderWithinTheSdkLimit() {
        val strip = List(70) { "camera$it" to VideoSize(160, 90) }
        val layout = groupVideoLayout(strip + (screen to VideoSize(1080, 1920)) + ("camera69" to VideoSize(800, 600)))
        assertEquals(64, layout.size)
        assertEquals(listOf(screen, "camera69") + strip.take(62).map { it.first }, layout.keys.toList())
        assertEquals(VideoSize(800, 600), layout["camera69"])
    }

    @Test
    fun enabledCameraWaitsForSuccessfulDrawAndStaysVisibleAcrossGapsUntilDetached() {
        var now = 0L
        val video = GroupVideo(clock = { now })
        val visibility = mutableListOf<Boolean>()
        var ready = false
        val tile = video.Tile(camera, { _, _ -> ready }, inferCamera = false) { visibility += it }
        tile.resize(320, 180)
        assertFalse(video.draw(frame(camera), pixels))
        assertTrue(visibility.isEmpty())
        ready = true
        assertTrue(video.draw(frame(camera), pixels))
        now = 60_000
        video.nextLayout()
        assertEquals(listOf(true), visibility)
        assertTrue(video.activeCameras.value.isEmpty())
        tile.detach()
        assertEquals(listOf(true, false), visibility)
        assertFalse(video.draw(frame(camera), pixels))
        assertNull(video.nextLayout())
    }

    @Test
    fun cameraBecomingKnownKeepsItsFrameAndCancelsOnlyItsOwnExpiry() {
        var now = 0L
        val video = GroupVideo(clock = { now })
        val visibility = mutableListOf<Boolean>()
        val tile = video.Tile(camera, { _, _ -> true }, inferCamera = true) { visibility += it }
        tile.resize(320, 180)
        video.Tile(other, { _, _ -> true }, inferCamera = true) {}.resize(320, 180)
        video.draw(frame(camera), pixels)
        video.draw(frame(other), pixels)
        tile.updateInference(false)
        assertEquals(setOf(other), video.activeCameras.value)
        now = 4_000
        video.nextLayout()
        assertTrue(video.activeCameras.value.isEmpty())
        assertEquals(listOf(true), visibility)
        tile.updateInference(true)
        assertEquals(listOf(true, false), visibility)
        assertTrue(video.draw(frame(camera), pixels))
        assertEquals(setOf(camera), video.activeCameras.value)
    }

    @Test
    fun oneReaderFollowsEveryVisibleSourceUntilTheLastSurfaceLeaves() = runTest {
        val video = GroupVideo()
        val states = mutableListOf<Boolean>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { video.receiving.toList(states) }
        val strip = video.Tile(camera, { _, _ -> true }, inferCamera = true) {}
        val main = video.Tile(screen, { _, _ -> true }, inferCamera = false) {}
        val stripOnly = mapOf(camera to VideoSize(320, 180))
        strip.resize(0, 100)
        assertNull(video.nextLayout())
        strip.resize(320, 180)
        yield()
        assertEquals(stripOnly, video.layout)
        main.resize(1080, 1920)
        yield()
        assertEquals(stripOnly + (screen to VideoSize(720, 1280)), video.layout)
        main.resize(1920, 1080)
        yield()
        assertEquals(stripOnly + (screen to VideoSize(1280, 720)), video.layout)
        strip.resize(200, 200)
        assertEquals(mapOf(camera to VideoSize(200, 200), screen to VideoSize(1280, 720)), video.layout)
        main.detach()
        yield()
        assertEquals(mapOf(camera to VideoSize(200, 200)), video.layout)
        strip.detach()
        yield()
        assertNull(video.nextLayout())
        assertEquals(listOf(false, true, false), states)
    }

    @Test
    fun exactAuthorSelectsDeviceAndTrackAndDropsUnknownOrAbsentSources() {
        val video = GroupVideo()
        val rendered = mutableListOf<String>()
        for (author in listOf(camera, screen, other)) {
            video.Tile(author, { frame, data ->
                assertEquals(author, frame.author)
                assertSame(pixels, data)
                rendered += author
                true
            }, inferCamera = author != screen) {}.resize(100, 100)
        }
        assertFalse(video.draw(frame(null), pixels))
        assertFalse(video.draw(frame(""), pixels))
        assertFalse(video.draw(frame("u8:d0:sCAMERA"), pixels))
        assertTrue(video.draw(frame(screen), pixels))
        assertTrue(video.draw(frame(other), pixels))
        assertTrue(video.draw(frame(camera), pixels))
        assertEquals(listOf(screen, other, camera), rendered)
        assertEquals(setOf(other, camera), video.activeCameras.value)
    }

    @Test
    fun largeAndStripShareTheReadButBecomeVisibleIndependently() {
        val video = GroupVideo()
        val cameraFrame = frame(camera)
        val largeVisibility = mutableListOf<Boolean>()
        val stripVisibility = mutableListOf<Boolean>()
        var largeFrames = 0
        var stripFrames = 0
        val large = video.Tile(camera, { frame, data ->
            assertSame(cameraFrame, frame)
            assertSame(pixels, data)
            largeFrames++
            true
        }, inferCamera = true) { largeVisibility += it }
        val strip = video.Tile(camera, { frame, data ->
            assertSame(cameraFrame, frame)
            assertSame(pixels, data)
            ++stripFrames > 1
        }, inferCamera = true) { stripVisibility += it }
        large.resize(1280, 720)
        strip.resize(160, 90)
        assertEquals(mapOf(camera to VideoSize(1280, 720)), video.layout)
        assertTrue(video.draw(cameraFrame, pixels))
        assertEquals(listOf(true), largeVisibility)
        assertTrue(stripVisibility.isEmpty())
        repeat(2) { assertTrue(video.draw(cameraFrame, pixels)) }
        assertEquals(listOf(true), stripVisibility)
        large.detach()
        assertEquals(mapOf(camera to VideoSize(160, 90)), video.layout)
        assertEquals(setOf(camera), video.activeCameras.value)
        assertTrue(video.draw(cameraFrame, pixels))
        assertEquals(3, largeFrames)
        assertEquals(4, stripFrames)
        assertEquals(listOf(true, false), largeVisibility)
        video.clearFrames()
        assertTrue(video.draw(cameraFrame, pixels))
        assertEquals(listOf(true, false, true), stripVisibility)
        strip.detach()
        assertTrue(video.activeCameras.value.isEmpty())
        assertFalse(video.draw(cameraFrame, pixels))
        assertEquals(listOf(true, false, true, false), stripVisibility)
    }

    @Test
    fun detachDuringDeliveryDiscardsLateSuccessAndSkipsRemovedCopies() {
        val video = GroupVideo()
        val visibility = mutableListOf<Boolean>()
        val copy = video.Tile(camera, { _, _ -> error("Detached copy") }, inferCamera = true) { visibility += it }
        lateinit var main: GroupVideo.Tile
        main = video.Tile(camera, { _, _ ->
            main.detach()
            copy.detach()
            true
        }, inferCamera = true) { visibility += it }
        main.resize(1280, 720)
        copy.resize(160, 90)
        assertFalse(video.draw(frame(camera), pixels))
        assertFalse(video.draw(frame(camera), pixels))
        assertTrue(visibility.isEmpty())
        assertTrue(video.activeCameras.value.isEmpty())
        assertNull(video.nextLayout())
    }

    @Test
    fun unknownCameraExpiresInSilenceButRemainsSubscribedUntilANewFrameArrives() {
        var now = 0L
        val video = GroupVideo(clock = { now })
        val visibility = mutableListOf<Boolean>()
        var ready = false
        video.Tile(camera, { _, _ -> ready }, inferCamera = true) { visibility += it }.resize(320, 180)
        assertFalse(video.draw(frame(camera), pixels))
        assertTrue(video.activeCameras.value.isEmpty())
        ready = true
        assertTrue(video.draw(frame(camera), pixels))
        val active = video.activeCameras.value
        assertEquals(setOf(camera), active)
        now = 2_900
        assertTrue(video.draw(frame(camera), pixels))
        now = 5_899
        video.nextLayout()
        assertSame(active, video.activeCameras.value)
        assertEquals(listOf(true), visibility)
        now = 5_900
        assertEquals(mapOf(camera to VideoSize(320, 180)), video.nextLayout())
        assertTrue(video.activeCameras.value.isEmpty())
        assertEquals(listOf(true, false), visibility)
        now = 10_000
        video.nextLayout()
        assertFalse(video.draw(frame(other), pixels))
        assertTrue(video.activeCameras.value.isEmpty())
        assertTrue(video.draw(frame(camera), pixels))
        assertEquals(setOf(camera), video.activeCameras.value)
        assertEquals(listOf(true, false, true), visibility)
    }

    @Test
    fun onlyChangedCameraSetsArePublishedAndScreenSharingNeverTimesOut() = runTest {
        var now = 100L
        val video = GroupVideo(clock = { now })
        val published = mutableListOf<Set<String>>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            video.activeCameras.collect { published += it }
        }
        val sharing = mutableListOf<Boolean>()
        video.Tile(screen, { _, _ -> true }, inferCamera = false) { sharing += it }.resize(800, 600)
        video.Tile(camera, { _, _ -> true }, inferCamera = true) {}.resize(320, 180)
        video.Tile(camera, { _, _ -> true }, inferCamera = true) {}.resize(160, 90)
        video.Tile(other, { _, _ -> true }, inferCamera = true) {}.resize(160, 90)
        video.draw(frame(screen), pixels)
        yield()
        video.draw(frame(camera), pixels)
        yield()
        now = 1_000
        video.draw(frame(other), pixels)
        yield()
        now = 3_100
        video.nextLayout()
        yield()
        assertEquals(setOf(other), video.activeCameras.value)
        now = 60_000
        video.nextLayout()
        yield()
        assertEquals(
            listOf(emptySet(), setOf(camera), setOf(camera, other), setOf(other), emptySet()),
            published,
        )
        assertEquals(listOf(true), sharing)
        video.clearFrames()
        assertEquals(listOf(true, false), sharing)
    }

    @Test
    fun stopDuringRenderCannotRestoreAnOldStreamsCameraSet() {
        val video = GroupVideo(clock = { 0L })
        val visibility = mutableListOf<Boolean>()
        video.Tile(camera, { _, _ -> true }, inferCamera = true) { visibility += it }.resize(320, 180)
        video.Tile(other, { _, _ ->
            video.clearFrames()
            true
        }, inferCamera = true) { visibility += it }.resize(320, 180)
        assertTrue(video.draw(frame(camera), pixels))
        assertFalse(video.draw(frame(other), pixels))
        assertTrue(video.activeCameras.value.isEmpty())
        assertEquals(listOf(true, false), visibility)
    }
}
