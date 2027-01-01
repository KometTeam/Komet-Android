package pw.komet.app.frontend.webapp

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAppOriginTest {
    @Test
    fun onlyHttpsHasAnOriginAndTheDefaultPortIsTheSameOrigin() {
        assertEquals("https://app.example.ru", WebAppOrigin.of("https://App.Example.ru/path?q=1#x"))
        assertEquals("https://app.example.ru:8443", WebAppOrigin.of("https://app.example.ru:8443/"))
        assertTrue(WebAppOrigin.same("https://app.example.ru:443/other", "https://app.example.ru"))
        assertFalse(WebAppOrigin.same("https://evil.ru/https://app.example.ru", "https://app.example.ru"))
        assertFalse(WebAppOrigin.same("https://app.example.ru.evil.ru/", "https://app.example.ru"))
        assertNull(WebAppOrigin.of("http://app.example.ru/"))
        assertNull(WebAppOrigin.of("javascript:alert(1)"))
        assertNull(WebAppOrigin.of(null))
    }

    @Test
    fun anAnswerGoesToTheTopDocumentOfTheOriginAsAJsonString() {
        val script = WebAppOrigin.deliveryScript(
            "https://app.example.ru",
            "WebAppGetLaunchContext",
            buildJsonObject {
                put("requestId", "r\"1")
                put("entryPoint", "url")
            },
            private = false,
        )
        assertEquals(
            "if (window === window.top && location.origin === \"https://app.example.ru\") " +
                "{ window.__kometWebAppDeliver(\"WebAppGetLaunchContext\", \"{\\\"requestId\\\":\\\"r\\\\\\\"1\\\",\\\"entryPoint\\\":\\\"url\\\"}\", false); }",
            script,
        )
        assertTrue(WebAppOrigin.SHIM.contains("window.WebViewHandler"))
        assertFalse(WebAppOrigin.SHIM.contains("window.PrivateWebViewHandler"))
        val enabled = WebAppOrigin.privateChannelScript("https://app.example.ru", true)
        assertTrue(enabled.contains("location.origin === \"https://app.example.ru\""))
        assertTrue(enabled.contains("window.PrivateWebViewHandler ="))
        assertTrue(WebAppOrigin.privateChannelScript("https://app.example.ru", false).contains("delete window.PrivateWebViewHandler"))
        assertEquals("\"x\"", JsonPrimitive("x").toString())
    }
}
