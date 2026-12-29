package pw.komet.app.core.calls

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallVideoPixelsTest {
    @Test
    fun paddedRowsAndSharedChromaArePackedInUprightPlaneOrder() {
        val luma = ByteBuffer.wrap(byteArrayOf(0, 1, 2, 3, 4, 0, 0, 5, 6, 7, 8)).apply { position(1) }
        val uv = ByteBuffer.wrap(byteArrayOf(9, 11, 10, 12))
        val expected = mapOf(
            0 to byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12),
            90 to byteArrayOf(5, 1, 6, 2, 7, 3, 8, 4, 9, 10, 11, 12),
            180 to byteArrayOf(8, 7, 6, 5, 4, 3, 2, 1, 10, 9, 12, 11),
            270 to byteArrayOf(4, 8, 3, 7, 2, 6, 1, 5, 10, 9, 12, 11),
        )
        for ((rotation, bytes) in expected) {
            val pixels = CameraPixels(VideoSize(4, 2), rotation)
            pixels.copyPlane(0, luma, 6, 1)
            pixels.copyPlane(1, uv, 4, 2)
            pixels.copyPlane(2, uv.duplicate().apply { position(1) }, 4, 2)
            assertEquals(if (rotation % 180 == 0) VideoSize(4, 2) else VideoSize(2, 4), pixels.upright)
            assertArrayEquals(bytes, pixels.i420)
            assertEquals(1, luma.position())
        }
    }

    @Test
    fun separatedChromaSamplesAreReadAcrossPaddedRows() {
        val pixels = CameraPixels(VideoSize(4, 4), 90)
        val plane = ByteBuffer.wrap(byteArrayOf(1, 0, 0, 0, 2, 0, 0, 0, 3, 0, 0, 0, 4))
        pixels.copyPlane(1, plane, 8, 4)
        assertArrayEquals(byteArrayOf(3, 1, 4, 2), pixels.i420.copyOfRange(16, 20))
    }

    @Test
    fun oddPeerDimensionsUseCeilingChromaAndNoColourChannelsAreReversed() {
        val pixels = PeerPixels(3, 3)
        val data = intArrayOf(
            16, 235, 82,
            16, 235, 82,
            41, 41, 145,
            128, 90, 240, 54,
            128, 240, 110, 34,
        )
        pixels.convert(ByteArray(data.size) { data[it].toByte() })
        assertEquals(0xff000000.toInt(), pixels.argb[0])
        assertEquals(0xffffffff.toInt(), pixels.argb[1])
        assertEquals(255, pixels.argb[2] shr 16 and 255)
        assertEquals(255, pixels.argb[6] and 255)
        assertEquals(255, pixels.argb[8] shr 8 and 255)
    }

    @Test
    fun requestsTrackTheViewWithoutAskingForMoreThanHD() {
        assertNull(VideoSize.forView(0, 16))
        assertEquals(VideoSize(144, 256), VideoSize.forView(144, 256))
        assertEquals(VideoSize(720, 1280), VideoSize.forView(1080, 1920))
        assertEquals(VideoSize(1280, 640), VideoSize.forView(6000, 3000))
        assertEquals(VideoSize(720, 720), VideoSize.forView(900, 900))
    }

    @Test
    fun aPeerAppearsOnTheFirstFrameAndExpiresOnlyAfterASustainedGap() {
        val presence = PeerVideoPresence()
        assertFalse(presence.visible(100, false))
        assertTrue(presence.visible(200, true))
        assertTrue(presence.visible(1_500, false))
        assertTrue(presence.visible(2_000, true))
        assertTrue(presence.visible(3_999, false))
        assertFalse(presence.visible(4_000, false))
        assertTrue(presence.visible(4_100, true))
    }
}
