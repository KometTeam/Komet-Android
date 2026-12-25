package pw.komet.app.data.media.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneCurveTest {
    @Test
    fun theStraightCurveMapsEveryLevelToItself() {
        val lut = ToneCurve().lut()

        assertTrue(ToneCurve().identity)
        (0..255).forEach { assertEquals(it, lut[it]) }
    }

    @Test
    fun aCurveIsStraightBetweenItsPoints() {
        val curve = ToneCurve(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 1f), CurvePoint(1f, 1f)))

        assertEquals(0.5f, curve.valueAt(0.25f), 0.0001f)
        assertEquals(1f, curve.valueAt(0.75f), 0.0001f)
        assertFalse(curve.identity)
    }

    @Test
    fun theMasterRunsAfterTheChannel() {
        val inverted = ToneCurve(listOf(CurvePoint(0f, 1f), CurvePoint(1f, 0f)))
        val darkened = ToneCurve(listOf(CurvePoint(0f, 0f), CurvePoint(1f, 0.5f)))
        val tables = ToneCurves(master = darkened, red = inverted).tables()

        assertEquals(128, tables.red[0])
        assertEquals(0, tables.red[255])
        assertEquals(128, tables.green[255])
    }

    @Test
    fun tablesKeepAlpha() {
        val inverted = ToneCurve(listOf(CurvePoint(0f, 1f), CurvePoint(1f, 0f)))
        val pixels = intArrayOf(argb(33, 0, 100, 255))

        ToneCurves(red = inverted, green = inverted, blue = inverted).tables().applyTo(pixels)

        assertEquals(argb(33, 255, 155, 0), pixels[0])
    }

    @Test
    fun theEndsKeepTheirPlaceAndAnInnerPointStaysBetweenItsNeighbours() {
        val curve = ToneCurve(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.5f), CurvePoint(1f, 1f)))

        assertEquals(CurvePoint(0f, 1f), curve.movedPoint(0, 0.4f, 2f).points[0])
        assertEquals(CurvePoint(1f, 0f), curve.movedPoint(2, 0.1f, -1f).points[2])
        assertEquals(0.01f, curve.movedPoint(1, -3f, 0.5f).points[1].x, 0.0001f)
        assertEquals(0.99f, curve.movedPoint(1, 3f, 0.5f).points[1].x, 0.0001f)
    }

    @Test
    fun aPointIsAddedInOrderAndTheEndsCannotBeRemoved() {
        val (added, index) = ToneCurve().withPointAt(0.3f, 0.7f)

        assertEquals(1, index)
        assertEquals(listOf(0f, 0.3f, 1f), added.points.map { it.x })
        assertEquals(added, added.withoutPoint(0))
        assertEquals(added, added.withoutPoint(2))
        assertEquals(ToneCurve(), added.withoutPoint(1))
    }
}
