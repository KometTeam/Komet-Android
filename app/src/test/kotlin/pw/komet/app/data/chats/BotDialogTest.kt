package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ProtocolJson

class BotDialogTest {
    private val dialog = ChatPayload(
        id = JsonPrimitive(12L),
        type = "DIALOG",
        participants = mapOf("5" to JsonPrimitive(0), "9" to JsonPrimitive(0)),
        lastMessage = ContentMessagePayload(id = JsonPrimitive(1)),
    )

    private fun bot(chat: ChatPayload) = BotDialog.from(chat, 5L) { it == 9L }

    @Test
    fun onlyAConfirmedMatchingDialogPeerGetsBotActions() {
        assertNull(BotDialog.from(dialog, 5L) { null })
        assertNull(BotDialog.from(dialog, 5L) { false })
        assertNull(bot(dialog.copy(type = "CHAT")))
        assertNull(bot(dialog.copy(type = "CHANNEL")))
        assertNull(bot(dialog.copy(id = JsonPrimitive(0))))
        assertNull(bot(dialog.copy(participants = mapOf("8" to JsonPrimitive(0)))))
        val active = requireNotNull(bot(dialog))
        assertTrue(active.canStop)
        assertTrue(active.canStopAndDelete)
        assertFalse(active.needsStart)
    }

    @Test
    fun suspendedBotsOfferStartEvenWithHistoryAndNewBotsCannotBeStopped() {
        val row = ProtocolJson.decodeFromString(
            ChatPayload.serializer(),
            """{"id":12,"type":"DIALOG","lastMessage":{"id":1},"isSuspended":true}""",
        )
        val stopped = requireNotNull(bot(row))
        assertTrue(stopped.suspended)
        assertTrue(stopped.needsStart)
        assertFalse(stopped.canStop)
        assertFalse(stopped.canStopAndDelete)
        val fresh = requireNotNull(bot(dialog.copy(lastMessage = null)))
        assertTrue(fresh.needsStart)
        assertFalse(fresh.canStop)
    }

    @Test
    fun restrictionsAreIndependentAndAHiddenBotCannotBeStopped() {
        val restricted = requireNotNull(bot(dialog.copy(restrictions = JsonPrimitive(128))))
        assertFalse(restricted.canStop)
        assertFalse(restricted.canStopAndDelete)
        val noDelete = requireNotNull(bot(dialog.copy(restrictions = JsonPrimitive(1024))))
        assertTrue(noDelete.canStop)
        assertFalse(noDelete.canStopAndDelete)
        assertFalse(requireNotNull(bot(dialog.copy(status = "HIDDEN"))).canStop)
    }
}
