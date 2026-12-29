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
        override fun group(target: GroupTarget) = FakeStream().also {
            streams += it
            log += when (target) {
                is GroupTarget.Start -> "start ${target.chatId}"
                is GroupTarget.Join -> "join ${target.link}"
            }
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
        calls.setPeerFrame(key, true)
        assertTrue(calls.state.value!!.videoRoute)
        assertFalse(calls.state.value!!.cameraOn)
        calls.setCamera(key, true)
        calls.setPeerFrame(key, false)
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
        calls.setPeerFrame(first.key, true)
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
        calls.setPeerFrame(first.key, true)
        assertFalse(calls.state.value!!.showingVideo)
        calls.setCamera(second.key, true)
        calls.setPeerFrame(second.key, true)
        calls.setCamera(second.key, false)
        assertTrue(calls.state.value!!.videoRoute)
        calls.setPeerFrame(second.key, false)
        assertFalse(calls.state.value!!.videoRoute)
        assertTrue(media.running)
    }

    @Test
    fun peerMediaSurvivesFrameGapsAndMinimizingAndOffRejectsLateFrames() = runTest {
        val calls = controller()
        calls.onEvent(CallEvent.Incoming("in", 77, video = true))
        calls.answer()
        val key = calls.state.value!!.key
        assertNull(calls.state.value!!.peerMedia)
        val camera = PeerMedia(camera = true, screenSharing = false)
        calls.onEvent(CallEvent.MediaChanged("in", camera))
        backend.streams.single().started.complete("in")
        runCurrent()
        assertTrue(calls.state.value!!.peerVideo)
        assertFalse(calls.state.value!!.cameraOn)
        assertFalse(calls.state.value!!.peerFrame)
        calls.setPeerFrame(key, true)
        advanceTimeBy(10_000)
        assertTrue(calls.state.value!!.peerFrame)
        calls.setPeerFrame(key, false)
        assertTrue(ongoingCall(calls.state.value, inFront = false)!!.video)
        assertEquals(camera, calls.state.value!!.peerMedia)
        calls.onEvent(CallEvent.MediaChanged("other", PeerMedia(false, false)))
        assertEquals(camera, calls.state.value!!.peerMedia)
        calls.onEvent(CallEvent.MediaChanged("in", PeerMedia(false, true)))
        assertTrue(calls.state.value!!.videoRoute)
        assertFalse(calls.state.value!!.peerMedia!!.camera)
        calls.setPeerFrame(key, true)
        assertTrue(calls.state.value!!.peerFrame)
        calls.onEvent(CallEvent.MediaChanged("in", PeerMedia(false, false)))
        calls.setPeerFrame(key, true)
        assertFalse(calls.state.value!!.peerFrame)
        assertFalse(calls.state.value!!.videoRoute)
        assertTrue(media.running)
        calls.hangUp()
        calls.onEvent(CallEvent.MediaChanged("in", camera))
        assertNull(calls.state.value!!.peerMedia)
    }

    @Test
    fun outgoingMediaAndAcceptanceMayArriveBeforeTheOperationCompletes() = runTest {
        val calls = controller()
        calls.call(42)
        calls.onEvent(CallEvent.Accepted("out"))
        calls.onEvent(CallEvent.MediaChanged("out", PeerMedia(true, false)))
        calls.onEvent(CallEvent.MediaChanged("out", PeerMedia(true, true)))
        calls.onEvent(CallEvent.MediaChanged("other", PeerMedia(false, false)))
        backend.streams.single().started.complete("out")
        runCurrent()
        assertTrue(media.running)
        assertEquals(CallPhase.Active, calls.state.value!!.phase)
        assertEquals(PeerMedia(true, true), calls.state.value!!.peerMedia)
        assertTrue(calls.state.value!!.videoRoute)
    }

    @Test
    fun minimizedVideoKeepsItsCameraChoiceAndNeverSharesItWithAGroup() = runTest {
        val calls = controller()
        val room = GroupTarget.Start(-42)
        assertTrue(calls.call(7, video = true))
        backend.streams.single().started.complete("personal")
        runCurrent()
        calls.onEvent(CallEvent.Accepted("personal"))
        val key = calls.state.value!!.key
        calls.flipCamera(key)
        calls.setPeerFrame(key, true)
        calls.setPeerFrame(key, false)
        val bar = ongoingCall(calls.state.value, inFront = false)!!
        assertTrue(bar.video)
        assertEquals(key, bar.key)
        assertFalse(calls.group(room, "Team"))
        calls.setMuted(true)
        assertNull(ongoingCall(calls.state.value, inFront = true))
        assertTrue(calls.state.value!!.cameraOn)
        assertFalse(calls.state.value!!.frontCamera)
        assertTrue(calls.state.value!!.muted)
        calls.hangUp()
        assertTrue(calls.group(room, "Team"))
        backend.streams.last().started.complete("group")
        runCurrent()
        val groupKey = calls.state.value!!.key
        assertFalse(calls.call(8, video = true))
        calls.onEvent(CallEvent.Incoming("incoming", 8, video = true))
        runCurrent()
        assertEquals("reject incoming", backend.log.last())
        calls.setCamera(key, true)
        calls.setCamera(groupKey, true)
        calls.setPeerFrame(groupKey, true)
        calls.onEvent(CallEvent.MediaChanged("group", PeerMedia(true, true)))
        assertNull(calls.state.value!!.peerMedia)
        assertFalse(calls.state.value!!.showingVideo)
        assertFalse(ongoingCall(calls.state.value, inFront = false)!!.video)
        assertTrue(media.running)
    }

    @Test
    fun aGroupStartsWithoutRingingAndKeepsEarlyRosterUpdatesOnlyForItsConversation() = runTest {
        val calls = controller()
        val device = CallDevice("USER", "7", 0)
        val person = GroupParticipant(device, 7L, false, false, "ACTIVE")
        val tablet = person.copy(device = device.copy(index = 1))
        assertTrue(calls.group(GroupTarget.Start(-42), "Team"))
        assertFalse(calls.call(9))
        assertFalse(calls.group(GroupTarget.Join("another"), null))
        assertEquals(CallPhase.Connecting, calls.state.value?.phase)
        calls.onEvent(CallEvent.Incoming("incoming", 8L, false))
        calls.onEvent(GroupEvent.Roster("room", listOf(person)))
        calls.onEvent(GroupEvent.Roster("room", listOf(person, tablet, tablet)))
        calls.onEvent(GroupEvent.Roster("other", emptyList()))
        calls.onEvent(CallEvent.Ended("other", "HUNGUP"))
        backend.streams.single().started.complete("room")
        runCurrent()
        assertEquals(listOf("start -42", "reject incoming"), backend.log)
        assertEquals(CallPhase.Active, calls.state.value?.phase)
        assertTrue(media.running)
        assertEquals(listOf(person, tablet), calls.state.value?.group?.participants)
        calls.onEvent(GroupEvent.Speakers("room", setOf(device), device))
        calls.onEvent(GroupEvent.Network("room", mapOf(device to ParticipantNetwork(0.1, true, false))))
        assertTrue(calls.state.value?.group?.network?.get(device)?.bad == true)
        assertEquals(setOf(device), calls.state.value?.group?.speaking)
        calls.onEvent(GroupEvent.Roster("room", listOf(tablet.copy(muted = true))))
        assertTrue(calls.state.value!!.group!!.network.isEmpty())
        assertTrue(calls.state.value!!.group!!.speaking.isEmpty())
        assertNull(calls.state.value?.group?.dominant)
        assertTrue(calls.state.value!!.group!!.participants.single().muted == true)
        calls.onEvent(GroupEvent.Roster("room", emptyList()))
        assertTrue(media.running)
        calls.setMuted(true)
        assertTrue(backend.streams.single().silenced)
        assertNull(ongoingCall(calls.state.value, inFront = true))
        val bar = ongoingCall(calls.state.value, inFront = false)
        assertEquals("Team", bar?.title)
        assertEquals(1_000L, bar?.connectedAt)
        assertTrue(bar?.muted == true)
        calls.hangUp()
        runCurrent()
        assertFalse(media.running)
        assertEquals("hangUp room", backend.log.last())
        assertTrue(backend.streams.single().closed)
        assertNull(ongoingCall(calls.state.value, inFront = false))
    }

    @Test
    fun aLinkJoinsAnExistingRoomAndAFailedOrCancelledEntryNeverStartsAudio() = runTest {
        val calls = controller()
        val target = GroupTarget.Join("https://max.ru/joincall/token")
        calls.call(42)
        assertFalse(calls.group(target, null))
        assertEquals(42L, ongoingCall(calls.state.value, false)?.peerId)
        calls.hangUp()
        assertTrue(calls.group(target, null))
        backend.streams.last().started.completeExceptionally(IllegalStateException())
        runCurrent()
        assertFalse(media.running)
        assertEquals(CallEnd.Failed, calls.state.value?.end)
        assertTrue(backend.streams.last().closed)
        assertTrue(calls.group(target, null))
        calls.onEvent(CallEvent.Ended("room", "HUNGUP"))
        backend.streams.last().started.complete("room")
        runCurrent()
        assertFalse(media.running)
        assertEquals(CallEnd.HungUp, calls.state.value?.end)
        assertTrue(calls.group(target, null))
        val cancelled = backend.streams.last()
        val beforeCancel = backend.log.toList()
        calls.hangUp()
        cancelled.started.complete("late")
        runCurrent()
        assertEquals(beforeCancel, backend.log)
        assertFalse(media.running)
        assertTrue(cancelled.closed)
        assertTrue(calls.group(target, null))
        assertEquals("join https://max.ru/joincall/token", backend.log.last())
        backend.streams.last().started.complete("room")
        runCurrent()
        assertTrue(media.running)
        calls.onEvent(CallEvent.Ended("room", "HUNGUP"))
        assertFalse(media.running)
        assertEquals(CallEnd.HungUp, calls.state.value?.end)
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
