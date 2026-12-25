package pw.komet.app.data.links

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileLinkTest {
    @Test
    fun aPublicNameBecomesItsAddress() {
        assertEquals("https://max.ru/komet", ProfileLink.of("komet"))
        assertEquals("https://max.ru/komet", ProfileLink.of(" @komet "))
    }

    @Test
    fun aFullAddressIsKeptOnlyWithAPath() {
        assertEquals("https://max.ru/u/abc", ProfileLink.of("https://max.ru/u/abc"))
        assertNull(ProfileLink.of("https://max.ru/"))
    }

    @Test
    fun nothingIsNoLink() {
        assertNull(ProfileLink.of(null))
        assertNull(ProfileLink.of("  "))
        assertNull(ProfileLink.of("@"))
    }
}
