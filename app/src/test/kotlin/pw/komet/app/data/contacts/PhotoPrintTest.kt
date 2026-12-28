package pw.komet.app.data.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoPrintTest {
    @Test
    fun theSamePictureAtAnotherSizeOrCompressionMatchesAndAnotherDoesNot() {
        val bison = print(48, 48) { x, y -> rgb(90 + x, 60 + y / 2, 40) }
        val bisonLarger = print(96, 96) { x, y -> rgb(90 + x / 2 + (x + y) % 3, 60 + y / 4, 41) }
        val cat = print(48, 48) { x, y -> rgb(200 - y * 2, 200 - y * 2, 210 - x) }
        assertTrue(bison.sameAs(bisonLarger))
        assertFalse(bison.sameAs(cat))
    }

    @Test
    fun theCentreSquareIsCompared() {
        val square = print(48, 48) { x, _ -> rgb(x * 5, 0, 0) }
        val wide = print(96, 48) { x, _ -> if (x < 24 || x >= 72) rgb(0, 255, 0) else rgb((x - 24) * 5, 0, 0) }
        assertTrue(square.sameAs(wide))
        assertNull(PhotoPrint.of(IntArray(0), 0, 4))
    }

    @Test
    fun aCopyOfTheAvatarLeavesTheGalleryAndStaysOutOfLaterPages() {
        val history = ContactPhotoHistory()
            .append(ContactPhotoPage(listOf(ContactPhoto("cat"), ContactPhoto("bison-copy"))))
            .withCopy("bison-copy")
            .append(ContactPhotoPage(listOf(ContactPhoto("dog"))))
        assertEquals(listOf("bison", "cat", "dog"), history.gallery(ContactPhoto("bison"), "thumb").map { it.url })
    }

    private fun print(width: Int, height: Int, color: (Int, Int) -> Int): PhotoPrint =
        PhotoPrint.of(IntArray(width * height) { color(it % width, it / width) }, width, height)!!

    private fun rgb(r: Int, g: Int, b: Int) =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}
