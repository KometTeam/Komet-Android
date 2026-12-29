package pw.komet.app.backend.sdk

import kolibri.sdk.KolibriEvent
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ServerPush

class SdkEventsTest {
    @Test
    fun liveStreamEventsCarryAnExactMarkerIncludingAnExplicitStop() {
        val events = SdkEvents()
        fun change(time: String?, active: Boolean, id: String = "-5") =
            events.read(KolibriEvent("chat.live_stream_changed", "3", buildJsonObject {
                put("generation", "2")
                put("chat_id", id)
                if (time != null) put("update_time", time)
                put("active", active)
            }))

        assertEquals(SdkSignal.LiveStreamChanged("2", -5, 9_007_199_254_740_993L), change("9007199254740993", true))
        assertEquals(SdkSignal.LiveStreamChanged("2", -5, 0), change("0", false))
        assertNull(change(null, false))
        assertNull(change("-1", false))
        assertNull(change("0", true))
        assertNull(change("1", false))
        assertNull(change("1", true, id = "0"))
        assertNull(change("1", true, id = "bad"))
    }

    @Test
    fun onePacketIsPushedOnceThoughItComesAsTwoEvents() {
        val events = SdkEvents()

        assertTrue(events.read(mark("read_mark.changed", generation = 1, sequence = 4)) is SdkSignal.Push)
        assertNull(events.read(mark("packet", generation = 1, sequence = 4)))
        assertTrue(events.read(mark("read_mark.changed", generation = 2, sequence = 4)) is SdkSignal.Push)
    }

    @Test
    fun aCommentIsNeverDeliveredAsAChannelPostEvenWhenThePacketComesFirst() {
        val message = "84" + text("id") + "08" + text("sender") + "07" + text("time") + "0a" + text("text") + text("hello")
        val data = buildJsonObject {
            put("profile", "android")
            put("generation", "1")
            put("chat_id", "-5")
            put("post_id", "6")
            put("message", buildJsonObject {
                put("id", buildJsonObject { put("kind", "integer"); put("value", "8") })
                put("raw_msgpack_hex", message)
            })
            put("packet", buildJsonObject {
                put("opcode", 128)
                put("command", 0)
                put("sequence", 17)
                put("payload_bytes", 0)
                put("payload_hex", "83" + text("chatId") + "fb" + text("postId") + "06" + text("message") + message)
            })
        }
        val comment = KolibriEvent("comment.received", "1", data)
        val packet = KolibriEvent("packet", "2", data)
        for ((first, second) in listOf(comment to packet, packet to comment)) {
            val events = SdkEvents()
            val push = (events.read(first) as SdkSignal.Push).push as ServerPush.Comment
            assertEquals(-5L, push.chatId)
            assertEquals(6L, push.postId)
            assertEquals("hello", push.message.text)
            assertEquals("8", push.message.resolvedId)
            assertEquals(7L, push.message.resolvedSender)
            assertNull(events.read(second))
        }
        val typedOnly = KolibriEvent("comment.received", "3", JsonObject(data - "packet"))
        assertTrue((SdkEvents().read(typedOnly) as SdkSignal.Push).push is ServerPush.Comment)
        val fields = buildJsonObject {
            put("id", buildJsonObject { put("kind", "integer"); put("value", "8") })
            put("text", "hello")
            put("time", "10")
            put("sender", "7")
        }
        val noRaw = KolibriEvent("comment.received", "4", JsonObject(data - "packet" + ("message" to fields)))
        val push = (SdkEvents().read(noRaw) as SdkSignal.Push).push as ServerPush.Comment
        assertEquals("hello", push.message.text)
        assertEquals(7L, push.message.resolvedSender)
    }

    @Test
    fun stateLossAndAnEndedSessionAreSignals() {
        val events = SdkEvents()

        assertEquals(true, (events.read(KolibriEvent("state.changed", "1", buildJsonObject { put("state", 9) })) as SdkSignal.State).ready)
        assertEquals(SdkSignal.State(12), events.read(KolibriEvent("state.changed", "2", buildJsonObject { put("state", 12) })))
        assertEquals(SdkSignal.Lost, events.read(KolibriEvent("events.lost", "3", buildJsonObject { put("count", 5) })))
        assertEquals(SdkSignal.Expired, events.read(KolibriEvent("auth.session_ended", "4", buildJsonObject {})))
        assertNull(events.read(KolibriEvent("auth.request_rejected", "5", buildJsonObject { put("login_token_invalid", false) })))
        assertEquals(
            SdkSignal.Expired,
            events.read(KolibriEvent("auth.request_rejected", "6", buildJsonObject { put("login_token_invalid", true) })),
        )
    }

    @Test
    fun thePumpDeliversPushesAndHandsOnTheRest() = runTest {
        val pushes = mutableListOf<ServerPush>()
        val signals = mutableListOf<SdkSignal>()
        val events = flowOf(
            mark("read_mark.changed", generation = 1, sequence = 1),
            KolibriEvent("events.lost", "9", buildJsonObject {}),
        )

        SdkEventPump.start(this, events, deliver = { pushes += it }, onSignal = { signals += it }).join()

        assertTrue(pushes.single() is ServerPush.Mark)
        assertEquals(listOf<SdkSignal>(SdkSignal.Lost), signals)
    }

    private fun mark(kind: String, generation: Int, sequence: Int) = KolibriEvent(
        kind,
        "$generation$sequence",
        buildJsonObject {
            put("generation", generation.toString())
            put(
                "packet",
                buildJsonObject {
                    put("opcode", 130)
                    put("command", 0)
                    put("sequence", sequence)
                    put("payload_hex", "83" + text("chatId") + "05" + text("userId") + "07" + text("mark") + "0a")
                },
            )
        },
    )

    private fun text(value: String): String {
        val bytes = value.toByteArray()
        return "%02x".format(0xA0 + bytes.size) + bytes.joinToString("") { "%02x".format(it) }
    }
}
