package pw.komet.app.data.media.crop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropHandlesTest {
    private val frame = CropRect(100f, 100f, 500f, 900f)
    private val bounds = CropRect(0f, 0f, 600f, 1000f)
    private val reach = CropHandle.REACH_DP
    private val minSize = CropHandle.MIN_SIZE_DP

    @Test
    fun aCornerWinsOverTheSideItSharesAnEdgeWith() {
        assertEquals(CropHandle.TOP_LEFT, hitCropHandle(105f, 105f, frame, reach))
        assertEquals(CropHandle.BOTTOM_RIGHT, hitCropHandle(498f, 890f, frame, reach))
        assertEquals(CropHandle.LEFT, hitCropHandle(100f, 500f, frame, reach))
        assertEquals(CropHandle.BOTTOM, hitCropHandle(300f, 900f, frame, reach))
        assertEquals(CropHandle.INSIDE, hitCropHandle(300f, 500f, frame, reach))
        assertEquals(CropHandle.NONE, hitCropHandle(590f, 980f, frame, reach))
    }

    @Test
    fun theReachGrowsWithTheScreenDensity() {
        val density = 3f
        val corner = 60f

        assertEquals(CropHandle.INSIDE, hitCropHandle(100f + corner, 100f + corner, frame, reach))
        assertEquals(
            CropHandle.TOP_LEFT,
            hitCropHandle(100f + corner, 100f + corner, frame, reach * density),
        )
    }

    @Test
    fun anEdgeStopsAtTheBoundsAndNeverCrossesItsOpposite() {
        val pulledOut = moveCropHandle(frame, CropHandle.LEFT, dx = -400f, dy = 0f, bounds = bounds, minSize = minSize)
        assertEquals(bounds.left, pulledOut.left, 0.01f)

        val pushedThrough = moveCropHandle(frame, CropHandle.LEFT, dx = 900f, dy = 0f, bounds = bounds, minSize = minSize)
        assertTrue(pushedThrough.width >= minSize - 0.1f)
        assertTrue(pushedThrough.left < frame.right)
    }

    @Test
    fun theSmallestFrameIsMeasuredInTheUnitsItIsGiven() {
        val squeezed = moveCropHandle(frame, CropHandle.LEFT, dx = 900f, dy = 0f, bounds = bounds, minSize = minSize * 3f)

        assertEquals(minSize * 3f, squeezed.width, 0.01f)
    }

    @Test
    fun theFrameSlidesWholeAndIsPushedBackInsideTheBounds() {
        val moved = moveCropHandle(frame, CropHandle.INSIDE, dx = -500f, dy = 400f, bounds = bounds, minSize = minSize)

        assertEquals(bounds.left, moved.left, 0.01f)
        assertEquals(frame.width, moved.width, 0.01f)
        assertEquals(frame.height, moved.height, 0.01f)
        assertEquals(bounds.bottom, moved.bottom, 0.01f)
    }
}
