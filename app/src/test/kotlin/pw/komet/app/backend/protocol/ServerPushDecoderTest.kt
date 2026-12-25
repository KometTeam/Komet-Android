package pw.komet.app.backend.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.Opcode

class ServerPushDecoderTest {
    @Test
    fun `message fixture decodes string chat id`() {
        val push = decodeFixture(Opcode.NOTIF_MESSAGE, "message.json")

        assertTrue(push is ServerPush.Message)
        push as ServerPush.Message
        assertEquals(404L, push.chatId)
        assertEquals("fixture", push.message.text)
    }

    @Test
    fun `mark fixture decodes read state`() {
        val push = decodeFixture(Opcode.NOTIF_MARK, "mark.json") as ServerPush.Mark

        assertEquals(404L, push.chatId)
        assertEquals(202L, push.userId)
        assertEquals(1000L, push.mark)
        assertEquals(false, push.setAsUnread)
    }

    @Test
    fun `presence fixture normalizes numeric strings`() {
        val push = decodeFixture(Opcode.NOTIF_PRESENCE, "presence.json") as ServerPush.Presence

        assertEquals(202L, push.userId)
        assertEquals(1, push.status)
        assertEquals(999L, push.seen)
    }

    @Test
    fun `delete fixture accepts nested chat and mixed message ids`() {
        val push = decodeFixture(Opcode.NOTIF_MSG_DELETE, "messages_deleted.json")
            as ServerPush.MessagesDeleted

        assertEquals(404L, push.chatId)
        assertEquals(linkedSetOf("501", "502"), push.messageIds)
    }

    @Test
    fun `unknown opcode preserves raw payload`() {
        val push = ServerPushDecoder.decode(999, "{\"future\":true}")

        assertTrue(push is ServerPush.Unsupported)
        push as ServerPush.Unsupported
        assertEquals(999, push.rawOpcode)
        assertNull(push.opcode)
        assertTrue(push.payload.containsKey("future"))
    }

    @Test
    fun `malformed known payload becomes unsupported`() {
        val push = ServerPushDecoder.decode(Opcode.NOTIF_MESSAGE.wireValue, "{\"chatId\":404}")

        assertTrue(push is ServerPush.Unsupported)
        assertEquals(Opcode.NOTIF_MESSAGE, push?.opcode)
    }

    private fun decodeFixture(opcode: Opcode, name: String): ServerPush {
        val path = "/protocol/push/$name"
        val fixture = checkNotNull(javaClass.getResource(path)) { "Missing fixture $path" }.readText()
        return checkNotNull(ServerPushDecoder.decode(opcode.wireValue, fixture))
    }
}
