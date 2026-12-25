package pw.komet.app.backend.sdk

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContactPayload

class SdkWireTest {
    @Test
    fun aContactCardBecomesTheAppsModel() {
        val hex = "82" + text("id") + "ce000f4240" + text("names") + "91" + "82" +
            text("type") + text("CUSTOM") + text("firstName") + text("Анна")

        val contact = SdkWire.decode(hex, ContactPayload.serializer())

        assertEquals(1_000_000L, contact.resolvedId)
        assertEquals("Анна", contact.names.single().fullName())
    }

    @Test
    fun scalarsKeepTheirKindAndRange() {
        val value = SdkWire.decode("98" + "c0" + "c3" + "ff" + "d38000000000000000" + "cfffffffffffffffff" + "cb3ff8000000000000" + "cb4000000000000000" + "cb7ff8000000000000")

        assertEquals(
            listOf("null", "true", "-1", "-9223372036854775808", "18446744073709551615", "1.5", "2", "null"),
            (value as JsonArray).map { it.toString() },
        )
    }

    @Test
    fun bytesAndExtensionsAreWrappedAsTheBridgeWritesThem() {
        assertEquals(
            JsonObject(mapOf("\$bin" to JsonPrimitive("AQID"))),
            SdkWire.decode("c403010203"),
        )
        assertEquals(
            JsonObject(mapOf("\$ext" to JsonPrimitive(5), "data" to JsonPrimitive("AQ=="))),
            SdkWire.decode("d40501"),
        )
    }

    @Test
    fun keysThatAreNotTextBecomeText() {
        assertEquals(JsonObject(mapOf("7" to JsonNull)), SdkWire.decode("8107c0"))
    }

    @Test
    fun brokenDataIsRefused() {
        listOf(null, "", "c", "zz", "92c0", "c0c0", "dd7fffffff", "91".repeat(100) + "c0").forEach { hex ->
            assertThrows(hex.toString(), ApiException::class.java) { SdkWire.decode(hex) }
        }
    }

    private fun text(value: String): String {
        val bytes = value.toByteArray()
        return "%02x".format(0xA0 + bytes.size) + bytes.joinToString("") { "%02x".format(it) }
    }
}
