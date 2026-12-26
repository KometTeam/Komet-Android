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
    fun `a post id on the message or its reply routes only to comments`() {
        for (field in listOf(""""postId":"101"""", """"link":{"type":"REPLY","postId":101}""")) {
            val payload = """{"chatId":-7,"message":{"id":55,"text":"comment",$field}}"""
            val push = ServerPushDecoder.decode(Opcode.NOTIF_MESSAGE.wireValue, payload) as ServerPush.Comment
            assertEquals(101L, push.postId)
            assertEquals("55", push.message.resolvedId)
        }
    }

    @Test
    fun `a comment delete or reaction cannot mutate channel history`() {
        val deletion = ServerPushDecoder.decode(
            Opcode.NOTIF_MSG_DELETE.wireValue,
            """{"chat":{"id":-7},"postId":101,"messageIds":[55,"56"]}""",
        )
        assertEquals(ServerPush.CommentsDeleted(-7, 101, setOf("55", "56")), deletion)
        val counters = ServerPushDecoder.decode(
            Opcode.NOTIF_MSG_REACTIONS_CHANGED.wireValue,
            """{"chatId":-7,"postId":101,"messageId":"55","counters":[{"reaction":"👍","count":3}]}""",
        ) as ServerPush.CommentReactions
        assertEquals(3, counters.info.resolvedTotal)
        assertEquals(false, counters.own)
        val mine = ServerPushDecoder.decode(
            Opcode.NOTIF_OWN_REACTION_CHANGED.wireValue,
            """{"chatId":-7,"postId":101,"messageId":"55","reactionInfo":{"yourReaction":"👍"}}""",
        ) as ServerPush.CommentReactions
        assertEquals("👍", mine.info.yourReaction)
        assertTrue(mine.own)
    }

    @Test
    fun `a post's counters keep the own reaction and an own change sets it`() {
        val counters = ServerPushDecoder.decode(
            Opcode.NOTIF_MSG_REACTIONS_CHANGED.wireValue,
            """{"chatId":-7,"messageId":"55","totalCount":4,"counters":[{"reaction":"👍","count":4}]}""",
        ) as ServerPush.ReactionsChanged
        assertEquals(4, counters.info.resolvedTotal)
        assertEquals(false, counters.ownKnown)
        val mine = ServerPushDecoder.decode(
            Opcode.NOTIF_OWN_REACTION_CHANGED.wireValue,
            """{"chatId":-7,"messageId":"55","reactionInfo":{"yourReaction":"👍","totalCount":4}}""",
        ) as ServerPush.ReactionsChanged
        assertEquals("👍", mine.info.yourReaction)
        assertTrue(mine.ownKnown)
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
