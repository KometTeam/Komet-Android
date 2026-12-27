package pw.komet.app.data.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactPhotosTest {
    private val current = ContactPhoto("full", 1)

    @Test
    fun overlappingPagesAdvanceByServerRowsNotDistinctPhotosOrTheExtraAvatar() {
        val first = ContactPhotoHistory().append(page("a", "a", "b", total = 2))
        assertEquals(3, first.nextOffset)
        assertEquals(listOf("full", "a", "b"), first.urls())
        assertFalse(first.shouldLoad(page = 0, gallerySize = 3))
        assertTrue(first.shouldLoad(page = 2, gallerySize = 3))

        val second = first.append(page("b", "c", total = 8))
        assertEquals(5, second.nextOffset)
        assertEquals(listOf("full", "a", "b", "c"), second.urls())
        assertTrue(second.shouldLoad(page = 1, gallerySize = 4))

        val repeated = second.append(page("a", "c", total = 200))
        assertNull(repeated.nextOffset)
        assertFalse(repeated.shouldLoad(page = 3, gallerySize = 4))
        assertEquals(second.urls(), repeated.urls())
    }

    @Test
    fun currentAvatarStaysFirstAndAnIdSurvivesAChangeOfAddress() {
        val first = ContactPhotoHistory().append(
            ContactPhotoPage(listOf(ContactPhoto("other", 2), ContactPhoto("history", 1))),
        )
        val next = first.append(
            ContactPhotoPage(listOf(ContactPhoto("other-again", 2), ContactPhoto("third"))),
        )
        assertEquals(listOf("full", "other", "third"), next.urls())
        assertEquals(4, next.nextOffset)
    }

    @Test
    fun emptySingleOrOnlyCurrentAvatarVariantsLeaveTheOriginalAvatarAlone() {
        assertTrue(ContactPhotoHistory().shouldLoad(page = 0, gallerySize = 0))
        for (page in listOf(page(), page("history"), page("thumb", "thumb"), page("  "))) {
            val history = ContactPhotoHistory().append(page)
            assertTrue(history.urls().isEmpty())
            assertNull(history.nextOffset)
        }
        val aliases = ContactPhotoHistory().append(page("thumb", "full", "past"))
        assertEquals(listOf("full", "past"), aliases.urls())
    }

    @Test
    fun onePhotoWithMoreReportedCanGrowIntoAGalleryAndAnEmptyPageAlwaysStops() {
        val first = ContactPhotoHistory().append(page("thumb", total = 3))
        assertTrue(first.urls().isEmpty())
        assertEquals(1, first.nextOffset)
        assertTrue(first.shouldLoad(page = 0, gallerySize = 0))
        val second = first.append(page("older"))
        assertEquals(listOf("full", "older"), second.urls())
        assertNull(second.append(page(total = 30)).nextOffset)
    }

    @Test
    fun aFullPageWithoutATotalPrefetchesOnlyNearTheEnd() {
        val full = ContactPhotoHistory().append(ContactPhotoPage(List(50) { ContactPhoto("$it") }))
        assertFalse(full.shouldLoad(page = 47, gallerySize = 51))
        assertTrue(full.shouldLoad(page = 48, gallerySize = 51))
        assertEquals(50, full.nextOffset)
    }

    private fun page(vararg urls: String, total: Long? = null) =
        ContactPhotoPage(urls.map { ContactPhoto(it) }, total)

    private fun ContactPhotoHistory.urls() = gallery(current, "thumb").map { it.url }
}
