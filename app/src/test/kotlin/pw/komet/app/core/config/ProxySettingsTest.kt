package pw.komet.app.core.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProxySettingsTest {
    @Test
    fun portsOutsideTheRangeAreRefused() {
        assertEquals(1080, ProxySettings.parsePort(" 1080 "))
        assertNull(ProxySettings.parsePort("0"))
        assertNull(ProxySettings.parsePort("65536"))
        assertNull(ProxySettings.parsePort(""))
    }
}
