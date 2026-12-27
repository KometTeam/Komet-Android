package pw.komet.app.data.contacts

import org.junit.Assert.assertEquals
import org.junit.Test

class PresenceCodeTest {
    @Test
    fun theSdksNamedStatusesGoBackToTheServersNumbers() {
        assertEquals(0L, SdkContactSource.Presence.presenceCode("offline", null))
        assertEquals(1L, SdkContactSource.Presence.presenceCode("online", null))
        assertEquals(2L, SdkContactSource.Presence.presenceCode("was_recently", null))
        assertEquals(3L, SdkContactSource.Presence.presenceCode("was_long_ago", null))
        assertEquals(7L, SdkContactSource.Presence.presenceCode("unknown", 7L))
    }
}
