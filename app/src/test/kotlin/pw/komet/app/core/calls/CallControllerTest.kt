package pw.komet.app.core.calls

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallControllerTest {
    private class FakeStream : CallStream {
        val started = CompletableDeferred<String>()
        var closed = false
        var silenced = false
        override suspend fun started(): String = started.await()
        override val audio: Flow<ShortArray> = emptyFlow()
        override fun write(samples: ShortArray) = true
        override fun setMuted(muted: Boolean) { silenced = muted }
        override fun close() { closed = true }
    }

    private class FakeBackend : CallBackend {
        var videoInvitation = false
        val streams = ArrayList<FakeStream>()
        val log = ArrayList<String>()
        override fun call(userId: Long, video: Boolean) = FakeStream().also {
            videoInvitation = video
            streams += it
            log += "call $userId"
        }
        override fun answer(conversationId: String) = FakeStream().also { streams += it; log += "answer $conversationId" }
        override suspend fun reject(conversationId: String) { log += "reject $conversationId" }
        override suspend fun hangUp(conversationId: String?) { log += "hangUp $conversationId" }
    }

    private class FakeMedia : CallMedia {
        var running = false
        override fun start(stream: CallStream) { running = true }
        override fun stop() { running = false }
    }

    private val backend = FakeBackend()
    private val media = FakeMedia()

    private fun TestScope.controller() = CallController(backgroundScope, backend, media, clock = { 1_000L })

    @Test
    fun anAudioCallCanShowEitherCameraWithoutRestartingTheStream() = runTest {
        val calls = controller()
        calls.call(42)
        assertFalse(backend.videoInvitation)
        val stream = backend.streams.single()
        stream.started.complete("voice")
        runCurrent()
        calls.onEvent(CallEvent.Accepted("voice"))
        val key = calls.state.value!!.key
        assertFalse(calls.state.value!!.videoRoute)
        calls.setPeerVideo(key, true)
        assertTrue(calls.state.value!!.videoRoute)
        assertFalse(calls.state.value!!.cameraOn)
        calls.setCamera(key, true)
        calls.setPeerVideo(key, false)
        assertTrue(calls.state.value!!.videoRoute)
        calls.setCamera(key, false)
        assertFalse(calls.state.value!!.videoRoute)
        assertTrue(media.running)
        assertFalse(stream.closed)
        assertEquals(1, backend.streams.size)
        calls.setCamera(key, true)
        calls.hangUp()
        assertFalse(calls.state.value!!.showingVideo)
        calls.call(7)
        runCurrent()
        assertTrue(stream.closed)
        assertFalse(backend.streams.last().closed)
        assertFalse(calls.state.value!!.showingVideo)
    }

    @Test
    fun videoInvitationsDoNotEnableAnIncomingCameraOrLeakAcrossCalls() = runTest {
        val calls = controller()
        calls.call(42, video = true)
        assertTrue(backend.videoInvitation)
        val first = calls.state.value!!
        assertTrue(first.cameraOn)
        calls.setCamera(first.key, false)
        backend.streams.single().started.complete("out")
        runCurrent()
        calls.onEvent(CallEvent.Accepted("out"))
        assertFalse(calls.state.value!!.showingVideo)
        calls.setPeerVideo(first.key, true)
        assertTrue(calls.state.value!!.videoRoute)
        calls.hangUp()
        calls.setCamera(first.key, true)
        assertFalse(calls.state.value!!.showingVideo)
        calls.onEvent(CallEvent.Incoming("in", 77, video = true))
        val second = calls.state.value!!
        assertTrue(second.video)
        assertFalse(second.cameraOn)
        calls.answer()
        backend.streams.last().started.complete("in")
        runCurrent()
        calls.setCamera(first.key, true)
        calls.setPeerVideo(first.key, true)
        assertFalse(calls.state.value!!.showingVideo)
        calls.setCamera(second.key, true)
        calls.setPeerVideo(second.key, true)
        calls.setCamera(second.key, false)
        assertTrue(calls.state.value!!.videoRoute)
        calls.setPeerVideo(second.key, false)
        assertFalse(calls.state.value!!.videoRoute)
        assertTrue(media.running)
    }

    @Test
    fun anOutgoingCallRingsThenTalksOnceAcceptedAndEndsWhenThePeerHangsUp() = runTest {
        val calls = controller()
        assertTrue(calls.call(42))
        assertEquals(CallPhase.Requesting, calls.state.value?.phase)
        backend.streams.single().started.complete("c1")
        runCurrent()
        assertEquals(CallPhase.Ringing, calls.state.value?.phase)
        assertFalse(media.running)

        calls.onEvent(CallEvent.Accepted("c1"))
        assertEquals(CallPhase.Active, calls.state.value?.phase)
        assertEquals(1_000L, calls.state.value?.connectedAt)
        assertTrue(media.running)

        calls.onEvent(CallEvent.Ended("c1", "HUNGUP"))
        assertEquals(CallEnd.HungUp, calls.state.value?.end)
        assertFalse(media.running)
        runCurrent()
        assertTrue(backend.streams.single().closed)
        advanceTimeBy(2_000)
        assertNull(calls.state.value)
    }

    @Test
    fun anIncomingCallIsAnsweredOrDeclinedAndASecondOneIsRefused() = runTest {
        val calls = controller()
        calls.onEvent(CallEvent.Incoming("c2", callerId = 7, video = false))
        assertEquals(CallPhase.Incoming, calls.state.value?.phase)
        calls.onEvent(CallEvent.Incoming("c3", callerId = 8, video = false))
        runCurrent()
        assertEquals("reject c3", backend.log.single())

        calls.answer()
        assertEquals(CallPhase.Connecting, calls.state.value?.phase)
        assertTrue(media.running)
        backend.streams.single().started.complete("c2")
        runCurrent()
        assertEquals(CallPhase.Active, calls.state.value?.phase)

        calls.setMuted(true)
        assertTrue(backend.streams.single().silenced)
        assertTrue(calls.state.value!!.muted)
        calls.hangUp()
        runCurrent()
        assertEquals(listOf("reject c3", "answer c2", "hangUp c2"), backend.log)
    }

    @Test
    fun declinedBusyAndUnansweredCallsSayWhy() = runTest {
        val calls = controller()
        calls.onEvent(CallEvent.Incoming("c4", 7, video = true))
        calls.decline()
        runCurrent()
        assertEquals(CallEnd.Declined, calls.state.value?.end)
        assertEquals("reject c4", backend.log.last())
        advanceTimeBy(2_000)

        calls.onEvent(CallEvent.Incoming("c5", 7, video = false))
        calls.onEvent(CallEvent.Ended("c5", "CANCELED"))
        assertEquals(CallEnd.Missed, calls.state.value?.end)
        advanceTimeBy(2_000)

        calls.call(9)
        backend.streams.last().started.complete("c6")
        runCurrent()
        calls.onEvent(CallEvent.Ended("c6", "REJECTED"))
        assertEquals(CallEnd.Declined, calls.state.value?.end)
        advanceTimeBy(2_000)

        calls.call(9)
        backend.streams.last().started.completeExceptionally(IllegalStateException("refused"))
        runCurrent()
        assertEquals(CallEnd.Failed, calls.state.value?.end)
        advanceTimeBy(2_000)

        calls.call(9)
        backend.streams.last().started.completeExceptionally(CallRestricted())
        runCurrent()
        assertEquals(CallEnd.Restricted, calls.state.value?.end)
        advanceTimeBy(2_000)
        assertEquals(CallEnd.Restricted, calls.state.value?.end)
        advanceTimeBy(3_000)
        assertEquals(null, calls.state.value)
    }

    @Test
    fun eventsOfAnotherConversationAreIgnored() = runTest {
        val calls = controller()
        calls.onEvent(CallEvent.Incoming("c7", 7, video = false))
        calls.onEvent(CallEvent.Ended("other", "HUNGUP"))
        calls.onEvent(CallEvent.Accepted("c7"))
        assertEquals(CallPhase.Incoming, calls.state.value?.phase)
    }

    @Test
    fun sdkEventsAreRead() {
        fun data(text: String) = Json.parseToJsonElement(text) as JsonObject
        assertEquals(
            CallEvent.Incoming("a", 15, video = true, country = "RU", inContacts = true),
            CallEvent.of("call.incoming", data("""{"conversation_id":"a","caller_id":"15","call_type":"VIDEO","country":"RU","is_contact":true}""")),
        )
        assertEquals(CallEvent.Ended("a", "BUSY"), CallEvent.of("call.ended", data("""{"conversation_id":"a","reason":"BUSY"}""")))
        assertEquals(CallEvent.PeerMuted("a", true), CallEvent.of("call.peer_mute_changed", data("""{"conversation_id":"a","muted":true}""")))
        assertEquals(
            CallEvent.Quality("a", CallStats(CallQuality.Poor, receiveKbps = 1, sendKbps = 1)),
            CallEvent.of("call.network_quality", data("""{"conversation_id":"a","quality":{"level":"poor","recv_kbps":1,"send_kbps":1}}""")),
        )
        assertNull(CallEvent.of("call.speakers_changed", data("""{"conversation_id":"a"}""")))
    }
}
