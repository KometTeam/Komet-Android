package pw.komet.app.backend.sdk

import kolibri.sdk.KolibriEvent
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ServerPush

class SdkPushesTest {
    @Test
    fun aServerEventIsReadFromItsPacket() {
        val payload = "83" + text("chatId") + "05" + text("userId") + "07" + text("mark") + "0a"
        val push = SdkPushes.of(event("read_mark.changed", opcode = 130, payloadHex = payload))

        assertTrue(push is ServerPush.Mark)
        assertEquals(5L, (push as ServerPush.Mark).chatId)
    }

    @Test
    fun anOpcodeTheDecoderDoesNotTypeStaysUnsupported() {
        val push = SdkPushes.of(event("contact.changed", opcode = 131, payloadHex = "81" + text("contact") + "80"))

        assertEquals(131, (push as ServerPush.Unsupported).rawOpcode)
    }

    @Test
    fun aSettingsChangeBecomesNotifConfig() {
        val data = buildJsonObject {
            put("profile", "android-26.45.0")
            put("generation", "1")
            put(
                "config",
                buildJsonObject {
                    put("chats", kotlinx.serialization.json.buildJsonArray {
                        add(buildJsonObject {
                            put("chat_id", "-3")
                            put("dont_disturb_until", "-1")
                        })
                    })
                },
            )
        }
        val push = SdkPushes.of(KolibriEvent("config.changed", "1", data)) as ServerPush.Unsupported

        assertEquals(134, push.rawOpcode)
        assertEquals(JsonPrimitive(-1), push.payload["config"]!!.jsonObject["chats"]!!.jsonObject["-3"]!!.jsonObject["dontDisturbUntil"])
    }

    @Test
    fun connectionEventsAndBrokenPacketsAreNoPush() {
        assertNull(SdkPushes.of(KolibriEvent("state.changed", "1", buildJsonObject { put("state", 9) })))
        assertNull(SdkPushes.of(event("message.received", opcode = 128, payloadHex = "zz")))
    }

    private fun event(kind: String, opcode: Int, payloadHex: String) = KolibriEvent(
        kind,
        "1",
        buildJsonObject {
            put(
                "packet",
                buildJsonObject {
                    put("opcode", opcode)
                    put("command", 0)
                    put("sequence", 1)
                    put("payload_hex", payloadHex)
                },
            )
        },
    )

    private fun text(value: String): String {
        val bytes = value.toByteArray()
        return "%02x".format(0xA0 + bytes.size) + bytes.joinToString("") { "%02x".format(it) }
    }
}
