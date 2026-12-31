package pw.komet.app.core.calls

import android.telecom.DisconnectCause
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CallControllerTest {
    private class FakeStream : CallStream {
        val started = CompletableDeferred<String>()
        var closed = false
        var silenced = false
        var videoReads = 0
        override val video: CallVideo? get() {
            videoReads++
            return null
        }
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
        var monitoring = false
        override fun start(stream: CallStream) { running = true }
        override fun monitorSelfSpeech(enabled: Boolean) { monitoring = enabled }
        override fun stop() { running = false }
    }

    private val backend = FakeBackend()
    private val media = FakeMedia()

    private fun TestScope.controller() = CallController(backgroundScope, backend, media, clock = { 1_000L })

    private class FakeTelecom : TelecomAdapter, TelecomControl {
        var available = true
        val admission = CompletableDeferred<Unit>()
        var activation = CompletableDeferred(true)
        var answerAllowed = true
        val log = mutableListOf<String>()
        lateinit var callbacks: TelecomCallbacks

        override fun register() = available

        override suspend fun addCall(call: CallState, callbacks: TelecomCallbacks, run: suspend (TelecomControl) -> Unit) {
            this.callbacks = callbacks
            log += "add ${call.outgoing} ${call.video}"
            admission.await()
            run(this)
        }

        override suspend fun activate(): Boolean {
            log += "active"
            return activation.await()
        }

        override suspend fun answer(video: Boolean): Boolean {
            log += "answer $video"
            return answerAllowed
        }

        override suspend fun mute(muted: Boolean) { log += "mute $muted" }
        override suspend fun video(video: Boolean) { log += "video $video" }
        override suspend fun disconnect(reason: CallEnd, remote: Boolean) { log += "end ${disconnectCode(reason, remote)}" }
    }

    private val telecom = FakeTelecom()
    private fun TestScope.managed() = CallController(backgroundScope, backend, media, { 1_000L }, telecom = telecom)

    @Test
    fun disconnectCausesDistinguishRemoteHangupBusyDeclineAndMissed() {
        assertEquals(DisconnectCause.REMOTE, disconnectCode(CallEnd.HungUp, remote = true))
        assertEquals(DisconnectCause.LOCAL, disconnectCode(CallEnd.HungUp, remote = false))
        assertEquals(DisconnectCause.MISSED, disconnectCode(CallEnd.Missed, remote = true))
        assertEquals(DisconnectCause.BUSY, disconnectCode(CallEnd.Busy, remote = true))
        assertEquals(DisconnectCause.REJECTED, disconnectCode(CallEnd.Declined, remote = false))
        assertEquals(DisconnectCause.REMOTE, disconnectCode(CallEnd.NoAnswer, remote = true))
        assertEquals(DisconnectCause.ERROR, disconnectCode(CallEnd.Restricted, remote = false))
        assertEquals(DisconnectCause.ERROR, disconnectCode(CallEnd.Failed, remote = false))
        assertEquals(CallEnd.Missed, telecomEnd(DisconnectCause.MISSED))
        assertEquals(CallEnd.Declined, telecomEnd(DisconnectCause.REJECTED))
        assertEquals(CallEnd.Busy, telecomEnd(DisconnectCause.BUSY))
        assertEquals(CallEnd.Failed, telecomEnd(DisconnectCause.ERROR))
        assertNull(telecomEnd(DisconnectCause.LOCAL))
    }

    @Test
    fun telecomAdmitsTheDialAndActivatesMediaOnlyWhenBothSidesAreReady() = runTest {
        val calls = managed()
        telecom.activation = CompletableDeferred()
        calls.call(42)
        runCurrent()
        assertTrue(backend.log.isEmpty())
        telecom.admission.complete(Unit)
        runCurrent()
        backend.streams.single().started.complete("out")
        runCurrent()
        assertEquals(listOf("add true false"), telecom.log)
        calls.onEvent(CallEvent.Accepted("out"))
        runCurrent()
        assertFalse(media.running)
        assertFalse(calls.state.value!!.mediaEnabled)
        telecom.activation.complete(true)
        runCurrent()
        assertTrue(media.running)
        calls.setCamera(calls.state.value!!.key, true)
        calls.setMuted(true)
        runCurrent()
        assertEquals(listOf("add true false", "active", "video true", "mute true"), telecom.log)
        telecom.callbacks.muted(false)
        assertFalse(backend.streams.single().silenced)
        calls.onEvent(CallEvent.Ended("out", null))
        runCurrent()
        assertEquals("end ${DisconnectCause.REMOTE}", telecom.log.last())
        assertFalse(media.running)
        assertEquals(listOf("call 42"), backend.log)
    }

    @Test
    fun externalAnswerHoldResumeAndDisconnectDoNotEchoCallCommands() = runTest {
        val calls = managed()
        calls.onEvent(CallEvent.Incoming("video", 42, true))
        assertFalse(calls.state.value!!.admitted)
        telecom.admission.complete(Unit)
        runCurrent()
        assertTrue(calls.state.value!!.admitted)
        telecom.callbacks.answer(video = true)
        calls.answer()
        calls.onEvent(CallEvent.MediaChanged("video", PeerMedia(camera = true, screenSharing = false)))
        backend.streams.single().started.complete("video")
        runCurrent()
        assertTrue(media.running)
        assertFalse(calls.state.value!!.cameraOn)
        assertEquals(listOf("answer video"), backend.log)
        calls.setMuted(true)
        telecom.callbacks.inactive()
        assertTrue(calls.state.value!!.held)
        assertTrue(ongoingCall(calls.state.value, false)!!.held)
        assertFalse(media.running)
        telecom.callbacks.muted(false)
        telecom.callbacks.active()
        assertTrue(calls.state.value!!.muted)
        assertTrue(media.running)
        assertFalse(calls.state.value!!.held)
        telecom.callbacks.disconnect()
        runCurrent()
        assertFalse(media.running)
        assertEquals(listOf("answer video", "hangUp video"), backend.log)
        assertEquals(listOf("add false true"), telecom.log)
    }

    @Test
    fun groupOnHoldStaysQuietIfResumeIsDeniedAndKeepsTheSameStream() = runTest {
        val calls = managed()
        telecom.admission.complete(Unit)
        calls.group(GroupTarget.Start(-42), "Team")
        runCurrent()
        val stream = backend.streams.single()
        stream.started.complete("room")
        runCurrent()
        assertEquals(listOf("add true false", "active"), telecom.log)
        telecom.callbacks.inactive()
        assertTrue(stream.silenced)
        assertFalse(media.running)
        telecom.activation = CompletableDeferred(false)
        calls.resume()
        runCurrent()
        assertTrue(calls.state.value!!.held)
        assertFalse(media.running)
        telecom.activation = CompletableDeferred(true)
        calls.resume()
        runCurrent()
        assertFalse(stream.silenced)
        assertTrue(media.running)
        assertEquals(1, backend.streams.size)
        calls.hangUp()
        runCurrent()
        assertEquals("end ${DisconnectCause.LOCAL}", telecom.log.last())
        assertEquals("hangUp room", backend.log.last())
    }

    @Test
    fun rejectedAdmissionNeverDialsOrStartsMediaAndLateAdmissionDoesNotReviveACall() = runTest {
        val calls = managed()
        calls.call(42)
        telecom.admission.completeExceptionally(IllegalStateException())
        runCurrent()
        assertEquals(CallEnd.Failed, calls.state.value!!.end)
        assertTrue(backend.log.isEmpty())
        assertFalse(media.running)
        val delayed = FakeTelecom()
        val other = CallController(backgroundScope, backend, media, { 1_000L }, telecom = delayed)
        other.call(45)
        runCurrent()
        other.hangUp()
        delayed.admission.complete(Unit)
        runCurrent()
        assertTrue(backend.log.isEmpty())
        assertEquals("end ${DisconnectCause.LOCAL}", delayed.log.last())
    }

    @Test
    fun unavailableRegistrationUsesLegacyAudioButADeniedCallNeverFallsBack() = runTest {
        val legacy = mutableListOf<Long>()
        val calls = CallController(
            backgroundScope, backend, media, { 1_000L }, telecom = telecom,
            prepareLegacy = { legacy.add(it.peerId) },
        )
        telecom.available = false
        calls.call(42)
        runCurrent()
        assertTrue(calls.state.value!!.admitted)
        assertFalse(calls.state.value!!.managed)
        assertEquals(listOf(42L), legacy)
        assertTrue(telecom.log.isEmpty())
        backend.streams.single().started.complete("out")
        runCurrent()
        calls.onEvent(CallEvent.Accepted("out"))
        assertTrue(media.running)
        calls.hangUp()
        calls.onEvent(CallEvent.Incoming("in", 43, false))
        runCurrent()
        assertEquals(listOf(42L), legacy)
        calls.answer()
        assertEquals(listOf(42L, 43L), legacy)
        assertTrue(media.running)
        calls.hangUp()
        telecom.available = true
        telecom.admission.completeExceptionally(IllegalStateException())
        calls.call(44)
        runCurrent()
        assertEquals(CallEnd.Failed, calls.state.value!!.end)
        assertEquals(listOf(42L, 43L), legacy)
        assertFalse(media.running)
    }

    @Test
    fun legacyAudioFocusRefusalPreventsDialAndRejectsAnIncomingCall() = runTest {
        val calls = CallController(backgroundScope, backend, media, { 1_000L }, prepareLegacy = { false })
        calls.call(42)
        assertEquals(CallEnd.Failed, calls.state.value!!.end)
        calls.onEvent(CallEvent.Incoming("in", 43, false))
        calls.answer()
        runCurrent()
        assertEquals(listOf("reject in"), backend.log)
        assertFalse(media.running)
    }

    @Test
    fun inAppAnswerGoesThroughTelecomAndAStaleHeadsetCannotControlTheNextCall() = runTest {
        val calls = managed()
        telecom.admission.complete(Unit)
        calls.onEvent(CallEvent.Incoming("one", 42, false))
        runCurrent()
        val old = telecom.callbacks
        calls.answer()
        assertTrue(backend.log.isEmpty())
        runCurrent()
        assertEquals("answer false", telecom.log.last())
        assertEquals(listOf("answer one"), backend.log)
        calls.hangUp()
        calls.onEvent(CallEvent.Incoming("two", 44, true))
        runCurrent()
        old.answer(video = false)
        old.disconnect()
        old.inactive()
        assertEquals(CallPhase.Incoming, calls.state.value!!.phase)
        telecom.callbacks.disconnect()
        runCurrent()
        assertEquals("reject two", backend.log.last())
        assertEquals(CallEnd.Declined, calls.state.value!!.end)
    }

    @Test
    fun failedActivationEndsTheRoomInsteadOfTakingAudioFromACellularCall() = runTest {
        val calls = managed()
        telecom.admission.complete(Unit)
        telecom.activation = CompletableDeferred(false)
        calls.group(GroupTarget.Start(-42), "Team")
        runCurrent()
        backend.streams.single().started.complete("room")
        runCurrent()
        assertEquals(CallEnd.Failed, calls.state.value!!.end)
        assertFalse(media.running)
        assertEquals("hangUp room", backend.log.last())
        assertEquals("end ${DisconnectCause.ERROR}", telecom.log.last())
    }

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
        calls.setPeerFrame(groupKey, true)
        calls.onEvent(CallEvent.MediaChanged("group", PeerMedia(true, true)))
        assertNull(calls.state.value!!.peerMedia)
        assertFalse(calls.state.value!!.showingVideo)
        assertFalse(ongoingCall(calls.state.value, inFront = false)!!.video)
        assertTrue(media.running)
    }

    @Test
    fun onlyAnUnmutedGroupWithActiveMediaMonitorsLocalSpeech() = runTest {
        val calls = managed()
        telecom.admission.complete(Unit)
        telecom.activation = CompletableDeferred()
        calls.group(GroupTarget.Join("link"), null)
        runCurrent()
        backend.streams.single().started.complete("room")
        runCurrent()
        assertFalse(media.monitoring)
        telecom.activation.complete(true)
        runCurrent()
        assertTrue(media.monitoring)
        calls.setMuted(true)
        assertFalse(media.monitoring)
        telecom.callbacks.muted(false)
        assertTrue(media.monitoring)
        telecom.callbacks.inactive()
        assertFalse(media.monitoring)
        telecom.callbacks.active()
        assertTrue(media.monitoring)
        calls.hangUp()
        assertFalse(media.monitoring)
        calls.call(42)
        runCurrent()
        backend.streams.last().started.complete("personal")
        runCurrent()
        calls.onEvent(CallEvent.Accepted("personal"))
        runCurrent()
        assertTrue(media.running)
        assertFalse(media.monitoring)
    }

    @Test
    fun groupCameraNeedsActiveMediaAndKeepsItsLensAcrossMinimizeAndHold() = runTest {
        val calls = managed()
        telecom.admission.complete(Unit)
        telecom.activation = CompletableDeferred()
        calls.group(GroupTarget.Start(-42), "Team")
        runCurrent()
        val stream = backend.streams.single()
        val key = calls.state.value!!.key
        calls.setCamera(key, true)
        assertFalse(calls.state.value!!.cameraOn)
        assertNull(calls.videoFor(key))
        stream.started.complete("room")
        runCurrent()
        assertEquals(CallPhase.Active, calls.state.value!!.phase)
        calls.setCamera(key, true)
        assertFalse(calls.state.value!!.cameraOn)
        assertNull(calls.videoFor(key))
        assertEquals(0, stream.videoReads)
        telecom.activation.complete(true)
        runCurrent()
        calls.videoFor(key)
        assertEquals(1, stream.videoReads)
        calls.setCamera(key, true)
        calls.flipCamera(key)
        runCurrent()
        assertEquals(listOf("add true false", "active", "video true"), telecom.log)
        assertTrue(ongoingCall(calls.state.value, inFront = false)!!.video)
        assertNull(ongoingCall(calls.state.value, inFront = true))
        telecom.callbacks.inactive()
        calls.setCamera(key, false)
        calls.flipCamera(key)
        assertNull(calls.videoFor(key))
        assertEquals(1, stream.videoReads)
        telecom.callbacks.active()
        assertTrue(calls.state.value!!.cameraOn)
        assertFalse(calls.state.value!!.frontCamera)
        calls.videoFor(key)
        assertEquals(2, stream.videoReads)
        calls.setCamera(key, false)
        runCurrent()
        assertEquals(listOf("add true false", "active", "video true", "video false"), telecom.log)
        calls.setCamera(key, true)
        calls.hangUp()
        calls.setCamera(key, true)
        assertFalse(calls.state.value!!.videoRoute)
        assertNull(calls.videoFor(key))
        calls.group(GroupTarget.Join("another"), null)
        runCurrent()
        backend.streams.last().started.complete("new")
        runCurrent()
        calls.setCamera(key, true)
        calls.flipCamera(key)
        assertNull(calls.videoFor(key))
        assertEquals(0, backend.streams.last().videoReads)
        assertFalse(calls.state.value!!.cameraOn)
        assertTrue(calls.state.value!!.frontCamera)
    }

    @Test
    fun groupVideoTracksRemoteScreensAndObservedCamerasWithoutReorderingSpeakers() = runTest {
        val calls = managed()
        val self = GroupParticipant(CallDevice("USER", "5", 0), 5, true, false, null, cameraKey = "self")
        val phone = GroupParticipant(CallDevice("USER", "7", 0), 7, false, false, null, cameraKey = "phone")
        val tablet = phone.copy(device = phone.device.copy(index = 1), cameraKey = "tablet")
        val sharing = tablet.copy(screenKey = "screen", screenSharing = true)
        telecom.admission.complete(Unit)
        calls.group(GroupTarget.Join("link"), null)
        runCurrent()
        val key = calls.state.value!!.key
        calls.onEvent(GroupEvent.Roster("room", listOf(self, phone, sharing)))
        backend.streams.single().started.complete("room")
        runCurrent()
        assertTrue(calls.state.value!!.videoRoute)
        assertFalse(calls.state.value!!.cameraOn)
        assertEquals(listOf("add true false", "active", "video true"), telecom.log)
        calls.setGroupCameras(key, setOf("phone", "self", "unknown", "screen"))
        calls.onEvent(GroupEvent.Roster("room", listOf(self, phone.copy(muted = true), tablet)))
        val roster = calls.state.value!!.group!!.participants
        assertEquals(listOf(self, phone.copy(muted = true), tablet), roster)
        calls.onEvent(GroupEvent.Speakers("room", setOf(tablet.device), tablet.device))
        calls.onEvent(GroupEvent.Network("room", emptyMap()))
        assertSame(roster, calls.state.value!!.group!!.participants)
        assertTrue(ongoingCall(calls.state.value, inFront = false)!!.video)
        calls.onEvent(GroupEvent.Roster("room", listOf(self, tablet)))
        calls.setGroupCameras(key, setOf("phone", "self"))
        calls.onEvent(GroupEvent.Roster("other", listOf(sharing)))
        runCurrent()
        assertFalse(calls.state.value!!.videoRoute)
        assertEquals(listOf("add true false", "active", "video true", "video false"), telecom.log)
        calls.setGroupCameras(key, setOf("tablet"))
        assertTrue(calls.state.value!!.videoRoute)
        calls.setGroupCameras(key, emptySet())
        assertFalse(calls.state.value!!.videoRoute)
        calls.setGroupCameras(key, setOf("tablet"))
        telecom.callbacks.inactive()
        calls.setGroupCameras(key, setOf("tablet"))
        telecom.callbacks.active()
        assertFalse(calls.state.value!!.videoRoute)
        calls.onEvent(GroupEvent.Roster("room", listOf(sharing)))
        calls.hangUp()
        calls.onEvent(GroupEvent.Roster("room", listOf(sharing)))
        calls.setGroupCameras(key, setOf("tablet"))
        assertFalse(calls.state.value!!.videoRoute)
    }

    @Test
    fun explicitGroupVideoDrivesTelecomWithoutAFrameAndOverridesLateObservations() = runTest {
        val calls = managed()
        val phone = GroupParticipant(CallDevice("USER", "7", 0), 7, false, false, null, cameraKey = "phone")
        val self = phone.copy(device = CallDevice("USER", "5", 0), userId = 5, cameraKey = "self", self = true, video = true)
        fun roster(video: Boolean?) = calls.onEvent(GroupEvent.Roster("room", listOf(self, phone.copy(video = video))))
        telecom.admission.complete(Unit)
        calls.group(GroupTarget.Join("link"), null)
        runCurrent()
        val key = calls.state.value!!.key
        roster(true)
        backend.streams.single().started.complete("room")
        runCurrent()
        assertEquals(listOf("add true false", "active", "video true"), telecom.log)
        calls.setGroupCameras(key, emptySet())
        telecom.callbacks.inactive()
        assertTrue(calls.state.value!!.videoRoute)
        telecom.callbacks.active()
        roster(false)
        calls.setGroupCameras(key, setOf("phone", "self"))
        runCurrent()
        assertFalse(calls.state.value!!.videoRoute)
        assertEquals("video false", telecom.log.last())
        roster(null)
        assertFalse(calls.state.value!!.videoRoute)
        calls.setGroupCameras(key, setOf("phone"))
        assertTrue(calls.state.value!!.videoRoute)
        roster(false)
        assertFalse(calls.state.value!!.videoRoute)
        roster(null)
        assertFalse(calls.state.value!!.videoRoute)
        calls.setCamera(key, true)
        roster(false)
        assertTrue(calls.state.value!!.videoRoute)
        calls.hangUp()
    }

    @Test
    fun groupSourceRequiresAnEnabledOrUnknownRemoteCameraUnlessSharing() {
        val phone = GroupParticipant(CallDevice("USER", "7", 0), 7, false, false, null, cameraKey = "phone")
        assertEquals("phone", phone.remoteSource)
        assertTrue(phone.inferCamera)
        assertEquals("phone", phone.copy(video = true).remoteSource)
        assertFalse(phone.copy(video = true).inferCamera)
        assertNull(phone.copy(video = false).remoteSource)
        assertFalse(phone.copy(video = false).inferCamera)
        assertNull(phone.copy(video = true, self = true).remoteSource)
        val sharing = phone.copy(video = false, screenSharing = true, screenKey = "screen")
        assertEquals("screen", sharing.remoteSource)
        assertFalse(sharing.inferCamera)
        assertTrue(GroupCall(null, listOf(sharing)).remoteVideo)
        assertTrue(GroupCall(null, listOf(phone.copy(video = true, cameraKey = null))).remoteVideo)
    }

    @Test
    fun aCameraObservationCannotMoveToAnotherDeviceOrSurviveAReplacedKey() {
        val phone = GroupParticipant(CallDevice("USER", "7", 0), 7, false, false, null, cameraKey = "phone")
        val room = GroupCall(null, listOf(phone)).withCameras(setOf("phone"))
        assertTrue(room.remoteVideo)
        for (replacement in listOf(
            phone.copy(device = phone.device.copy(index = 1)),
            phone.copy(cameraKey = "new"),
            phone.copy(self = true),
        )) {
            val changed = room.apply(GroupEvent.Roster("room", listOf(replacement)))
            assertFalse(changed.remoteVideo)
            assertFalse(changed.apply(GroupEvent.Roster("room", listOf(phone))).remoteVideo)
        }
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
