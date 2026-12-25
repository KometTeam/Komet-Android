package pw.komet.app.backend.sdk

import kolibri.sdk.KolibriEvent
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ServerPush

class SdkEventsTest {
    @Test
    fun onePacketIsPushedOnceThoughItComesAsTwoEvents() {
        val events = SdkEvents()

        assertTrue(events.read(mark("read_mark.changed", generation = 1, sequence = 4)) is SdkSignal.Push)
        assertNull(events.read(mark("packet", generation = 1, sequence = 4)))
        assertTrue(events.read(mark("read_mark.changed", generation = 2, sequence = 4)) is SdkSignal.Push)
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
