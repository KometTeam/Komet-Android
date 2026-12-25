package pw.komet.app.data.media.note

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteCameraChoiceTest {
    private val sizes = listOf(
        CameraSize(4000, 3000),
        CameraSize(1920, 1080),
        CameraSize(1280, 720),
        CameraSize(960, 720),
        CameraSize(640, 480),
        CameraSize(320, 240),
    )

    @Test
    fun `a 480 note is cut from the 720p frame`() {
        assertEquals(CameraSize(1280, 720), NoteCameraChoice.outputSize(sizes, 480))
    }

    @Test
    fun `a 1080 note needs a frame whose short side holds it`() {
        assertEquals(CameraSize(1920, 1080), NoteCameraChoice.outputSize(sizes, 1080))
    }

    @Test
    fun `a camera that reports nothing gets the target size`() {
        assertEquals(CameraSize(1280, 720), NoteCameraChoice.outputSize(emptyList(), 480))
    }

    @Test
    fun `a fixed range is preferred to a wider one holding the rate`() {
        val ranges = listOf(FpsRange(15, 30), FpsRange(30, 30), FpsRange(7, 30))

        assertEquals(FpsRange(30, 30), NoteCameraChoice.fpsRange(ranges, 30))
    }

    @Test
    fun `without a range holding the rate the fastest one is taken`() {
        val ranges = listOf(FpsRange(15, 30), FpsRange(30, 30), FpsRange(24, 30))

        assertEquals(FpsRange(30, 30), NoteCameraChoice.fpsRange(ranges, 60))
    }

    @Test
    fun `the bit rate follows the area and the frame rate`() {
        assertEquals(1_024_000, NoteCameraChoice.bitrate(480, 30))
        assertEquals(2_304_000, NoteCameraChoice.bitrate(720, 30))
        assertEquals(2_048_000, NoteCameraChoice.bitrate(480, 60))
    }
}
