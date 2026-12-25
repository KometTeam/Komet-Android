package pw.komet.app.frontend.chats.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.frontend.chats.chat.AlbumMosaic.Tile

class AlbumMosaicTest {
    private val unitsPerDp = 800f / 411f

    private fun overlap(a: Tile, b: Tile): Boolean {
        val eps = 0.5f
        return a.x + eps < b.x + b.width && b.x + eps < a.x + a.width && a.y + eps < b.y + b.height && b.y + eps < a.y + a.height
    }

    private fun assertSound(ratios: List<Float>) {
        val layout = AlbumMosaic.layout(ratios, unitsPerDp)
        assertEquals(ratios.size, layout.tiles.size)
        layout.tiles.forEach { t ->
            assertTrue("$t inside", t.x >= 0f && t.y >= 0f && t.x + t.width <= AlbumMosaic.WIDTH + 0.5f)
            assertTrue("$t has size", t.width > 0f && t.height > 0f)
        }
        for (i in layout.tiles.indices) for (j in i + 1 until layout.tiles.size) {
            assertFalse("${layout.tiles[i]} overlaps ${layout.tiles[j]} for $ratios", overlap(layout.tiles[i], layout.tiles[j]))
        }
    }

    @Test
    fun everyCountAndShapeLaysOutWithoutOverlap() {
        val shapes = listOf(0.5f, 0.75f, 1f, 1.33f, 1.78f, 2.5f)
        for (count in 2..10) {
            for (seed in shapes.indices) {
                assertSound(List(count) { shapes[(it * 7 + seed) % shapes.size] })
            }
        }
    }

    @Test
    fun twoSquaresSitSideBySideAtHalfTheWidthEach() {
        val tiles = AlbumMosaic.layout(listOf(1f, 1f), unitsPerDp).tiles
        assertEquals(400f, tiles[0].width)
        assertEquals(400f, tiles[1].x)
        assertEquals(tiles[0].height, tiles[1].height)
    }

    @Test
    fun aNarrowFirstPieceGetsAColumnWithTheRestStackedBesideIt() {
        val tiles = AlbumMosaic.layout(listOf(0.6f, 1.5f, 1.5f), unitsPerDp).tiles
        assertEquals(0f, tiles[0].x)
        assertEquals(tiles[1].x, tiles[2].x)
        assertEquals(tiles[1].y + tiles[1].height, tiles[2].y)
        assertEquals(tiles[0].height, tiles[1].height + tiles[2].height)
    }

    @Test
    fun aWideFirstOfFourSpansTheTopAboveThree() {
        val tiles = AlbumMosaic.layout(listOf(1.8f, 1f, 1f, 1f), unitsPerDp).tiles
        assertEquals(AlbumMosaic.WIDTH, tiles[0].width)
        assertEquals(setOf(tiles[0].height), tiles.drop(1).map { it.y }.toSet())
        assertEquals(AlbumMosaic.WIDTH, tiles.drop(1).sumOf { it.width.toDouble() }.toFloat(), 0.5f)
    }

    @Test
    fun manyPiecesFillEveryRowEdgeToEdge() {
        val layout = AlbumMosaic.layout(List(7) { 1.33f }, unitsPerDp)
        layout.tiles.groupBy { it.y }.values.forEach { row ->
            assertEquals(AlbumMosaic.WIDTH, row.sumOf { it.width.toDouble() }.toFloat(), 0.5f)
        }
        assertTrue(layout.tiles.groupBy { it.y }.size in 2..4)
    }

    @Test
    fun aHugeAlbumIsLaidOutAtOnce() {
        val started = System.nanoTime()
        val layout = AlbumMosaic.layout(List(2000) { if (it % 2 == 0) 1.5f else 0.7f }, 1f)
        assertEquals(2000, layout.tiles.size)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 2_000)
    }
}
