package pw.komet.app.data.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactSearchTest {
    @Test
    fun aNameMatchesIgnoringCase() {
        assertTrue(ContactSearch.matches("олег", "Олег Козлов", "+79991710000"))
        assertTrue(ContactSearch.matches("  КОЗ ", "Олег Козлов", ""))
        assertFalse(ContactSearch.matches("иван", "Олег Козлов", ""))
    }

    @Test
    fun aPhoneMatchesFromThreeDigitsWhateverIsAroundThem() {
        assertTrue(ContactSearch.matches("999 171", "Олег", "+79991710000"))
        assertTrue(ContactSearch.matches("+7999", "Олег", "+79991710000"))
        assertFalse(ContactSearch.matches("79", "Олег", "+79991710000"))
        assertFalse(ContactSearch.matches("123", "Олег", "+79991710000"))
    }

    @Test
    fun aBlankQueryKeepsEveryone() {
        val all = listOf(ContactEntry(1, "A", ""), ContactEntry(2, "B", ""))
        assertEquals(all, ContactSearch.filter(all, "  "))
        assertEquals(listOf(all[1]), ContactSearch.filter(all, "b"))
    }
}
