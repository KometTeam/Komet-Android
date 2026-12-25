package pw.komet.app.backend.sdk

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import pw.komet.app.core.config.ProxySettings
import pw.komet.app.core.config.ProxyType

class SdkConnectionTest {
    @Test
    fun proxiesBecomeTheSdksAddresses() {
        assertNull(SdkConnection.proxyUrl(ProxySettings()))
        assertEquals(
            "socks5://127.0.0.1:1080",
            SdkConnection.proxyUrl(ProxySettings(ProxyType.SOCKS5, "127.0.0.1", 1080)),
        )
        assertEquals(
            "http://us%20er:p%40ss%3Aw@[::1]:8080",
            SdkConnection.proxyUrl(ProxySettings(ProxyType.HTTP_CONNECT, "::1", 8080, "us er", "p@ss:w")),
        )
    }

    @Test
    fun theBundledRootsLoseTheirComments() {
        val bundled = File("src/main/assets/mincifry_ca.pem").readText()
        val blocks = SdkConnection.pemBlocks(bundled)

        assertEquals(2, Regex("BEGIN CERTIFICATE").findAll(blocks).count())
        assertFalse(blocks.contains("#"))
    }
}
