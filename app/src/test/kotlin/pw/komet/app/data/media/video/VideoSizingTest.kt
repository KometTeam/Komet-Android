package pw.komet.app.data.media.video

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoSizingTest {
    @Test
    fun aVideoIsShrunkByItsShortSideAndKeptEven() {
        assertEquals(VideoSize(1280, 720), VideoSizing.outputSize(1920f, 1080f, 720))
        assertEquals(VideoSize(480, 854), VideoSizing.outputSize(1080f, 1920f, 480))
        assertEquals(VideoSize(1920, 1080), VideoSizing.outputSize(1920f, 1080f, null))
        assertEquals(VideoSize(640, 360), VideoSizing.outputSize(640f, 360f, 720))
    }

    @Test
    fun theQualityStepsStopBelowTheVideoAndEndWithIt() {
        assertEquals(listOf(144, 240, 360, 480, 720, 1080), VideoSizing.qualityOptions(1080))
        assertEquals(listOf(144, 240, 360, 400), VideoSizing.qualityOptions(400))
        assertEquals(listOf(100), VideoSizing.qualityOptions(100))
    }

    @Test
    fun theBitrateFollowsTheOriginalsRuleAndItsLimits() {
        assertEquals(2_488_320, VideoSizing.bitrate(VideoSize(1280, 720), 30f))
        assertEquals(2_488_320, VideoSizing.bitrate(VideoSize(1280, 720), 0f))
        assertEquals(300_000, VideoSizing.bitrate(VideoSize(144, 256), 30f))
        assertEquals(12_000_000, VideoSizing.bitrate(VideoSize(3840, 2160), 60f))
    }

    @Test
    fun theEstimateIsTheBitrateOverTheKeptLength() {
        assertEquals(3_110_400L, VideoSizing.estimatedBytes(VideoSize(1280, 720), 30f, 10_000L))
    }
}
