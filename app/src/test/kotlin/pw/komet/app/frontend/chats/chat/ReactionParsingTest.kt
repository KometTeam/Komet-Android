package pw.komet.app.frontend.chats.chat

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.protocol.ReactionCounterPayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.protocol.ServerPushDecoder

class ReactionParsingTest {
    private fun message(info: ReactionInfoPayload?) = ContentMessagePayload(
        id = JsonPrimitive("m1"),
        sender = JsonPrimitive(10L),
        time = JsonPrimitive(100L),
        text = "hi",
        reactionInfo = info,
    )

    @Test
    fun countersBecomeOrderedChips() {
        val parsed = parseChatMessage(
            message(
                ReactionInfoPayload(
                    counters = listOf(
                        ReactionCounterPayload("👍", JsonPrimitive(3)),
                        ReactionCounterPayload("🔥", JsonPrimitive(1)),
                    ),
                    yourReaction = "👍",
                    totalCount = JsonPrimitive(4),
                ),
            ),
        )!!

        assertEquals(
            listOf(MessageReaction("👍", 3), MessageReaction("🔥", 1)),
            parsed.reactions,
        )
        assertEquals("👍", parsed.yourReaction)
    }

    @Test
    fun aMessageWithoutReactionsHasNone() {
        val parsed = parseChatMessage(message(null))!!

        assertTrue(parsed.reactions.isEmpty())
        assertNull(parsed.yourReaction)
    }

    @Test
    fun anEmptyOwnReactionIsTreatedAsUnset() {
        val parsed = parseChatMessage(
            message(ReactionInfoPayload(counters = emptyList(), yourReaction = "")),
        )!!

        assertNull(parsed.yourReaction)
    }

    @Test
    fun countersWithoutAnEmojiAreDropped() {
        val parsed = parseChatMessage(
            message(
                ReactionInfoPayload(
                    counters = listOf(
                        ReactionCounterPayload(null, JsonPrimitive(2)),
                        ReactionCounterPayload("", JsonPrimitive(2)),
                        ReactionCounterPayload("❤️", JsonPrimitive(2)),
                    ),
                ),
            ),
        )!!

        assertEquals(listOf(MessageReaction("❤️", 2)), parsed.reactions)
    }

    @Test
    fun aMissingTotalIsSummedFromTheCounters() {
        val info = ReactionInfoPayload(
            counters = listOf(
                ReactionCounterPayload("👍", JsonPrimitive(3)),
                ReactionCounterPayload("🔥", JsonPrimitive(4)),
            ),
        )

        assertEquals(7, info.resolvedTotal)
    }

    @Test
    fun reactionsSurviveTheRoundTripThroughStoredJson() {
        val original = message(
            ReactionInfoPayload(
                counters = listOf(ReactionCounterPayload("👍", JsonPrimitive(2))),
                yourReaction = "👍",
            ),
        )

        val json = ProtocolJson.encodeToString(ContentMessagePayload.serializer(), original)
        val restored = ProtocolJson.decodeFromString(ContentMessagePayload.serializer(), json)

        assertEquals(listOf(MessageReaction("👍", 2)), parseChatMessage(restored)!!.reactions)
        assertEquals("👍", parseChatMessage(restored)!!.yourReaction)
    }

    @Test
    fun theReactionsChangedPushIsDecoded() {
        val push = ServerPushDecoder.decode(
            Opcode.NOTIF_MSG_REACTIONS_CHANGED.wireValue,
            """
            {"chatId":77,"messageId":"m1",
             "reactionInfo":{"counters":[{"reaction":"👍","count":2}],
                             "yourReaction":"👍","totalCount":2}}
            """.trimIndent(),
        )

        assertTrue(push is ServerPush.ReactionsChanged)
        push as ServerPush.ReactionsChanged
        assertEquals(77L, push.chatId)
        assertEquals("m1", push.messageId)
        assertEquals(2, push.info?.resolvedTotal)
        assertEquals("👍", push.info?.yourReaction)
    }

    @Test
    fun aReactionsPushThatClearsEverythingLeavesNoReaction() {
        val push = ServerPushDecoder.decode(
            Opcode.NOTIF_MSG_REACTIONS_CHANGED.wireValue,
            """{"chatId":77,"messageId":"m1"}""",
        )

        assertTrue(push is ServerPush.ReactionsChanged)
        push as ServerPush.ReactionsChanged
        assertEquals(0, push.info.resolvedTotal)
        assertNull(push.info.yourReaction)
        assertTrue(push.ownKnown)
    }
}
