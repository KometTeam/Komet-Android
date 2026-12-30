package pw.komet.app.core.calls

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One call's audio in both directions, as the SDK hands it over ([kolibri.sdk.CallAudio]). */
interface CallStream {
    /** The conversation id once the call is up: ringing for an outgoing call, answered for an incoming one. */
    suspend fun started(): String

    val audio: Flow<ShortArray>
    val video: CallVideo? get() = null

    fun write(samples: ShortArray): Boolean

    fun setMuted(muted: Boolean)

    fun close()
}

interface CallBackend {
    fun call(userId: Long, video: Boolean): CallStream

    fun group(target: GroupTarget): CallStream

    fun answer(conversationId: String): CallStream

    suspend fun reject(conversationId: String)

    suspend fun hangUp(conversationId: String?)
}

/** The microphone and the loudspeaker of a call; started once the other side is there. */
interface CallMedia {
    fun start(stream: CallStream)

    fun monitorSelfSpeech(enabled: Boolean)

    fun stop()

    val stopping: Job? get() = null
}

enum class CallPhase { Incoming, Requesting, Ringing, Connecting, Active, Ended }

enum class CallEnd { HungUp, Declined, Busy, NoAnswer, Missed, Failed, Restricted }

/** The server would not let the call start: the peer takes calls from contacts only. Never retried. */
class CallRestricted : Exception()

data class CallState(
    val key: Long,
    val peerId: Long,
    val outgoing: Boolean,
    val video: Boolean,
    val phase: CallPhase,
    val conversationId: String? = null,
    val connectedAt: Long? = null,
    val muted: Boolean = false,
    val peerMuted: Boolean = false,
    val stats: CallStats? = null,
    val end: CallEnd? = null,
    val country: String? = null,
    val inContacts: Boolean? = null,
    val cameraOn: Boolean = false,
    val frontCamera: Boolean = true,
    val peerMedia: PeerMedia? = null,
    val peerFrame: Boolean = false,
    val group: GroupCall? = null,
    val admitted: Boolean = true,
    val managed: Boolean = false,
    val mediaEnabled: Boolean = phase == CallPhase.Active,
    val held: Boolean = false,
) {
    val live: Boolean get() = phase != CallPhase.Ended
    val quality: CallQuality? get() = stats?.quality
    val peerVideo: Boolean get() = peerMedia?.enabled ?: peerFrame
    val showingVideo: Boolean get() = cameraOn || peerVideo || (group?.remoteVideo == true && (mediaEnabled || held))
    val videoRoute: Boolean get() = showingVideo || (video && phase != CallPhase.Active && live)
}

private val CallState.videoEnabled: Boolean get() = phase == CallPhase.Active && mediaEnabled && !held
private val CallState.detectSelfSpeech: Boolean get() = group != null && mediaEnabled && !muted

/**
 * One call at a time, from the first ring to the line going quiet: what the screen, the
 * notification and the service follow. A call that ends stays [CallPhase.Ended] for
 * [lingerMillis], so its screen can say so, then the state clears.
 */
class CallController internal constructor(
    private val scope: CoroutineScope,
    private val backend: CallBackend,
    private val media: CallMedia,
    private val clock: () -> Long,
    private val lingerMillis: Long = 1_500,
    private val telecom: TelecomAdapter? = null,
    private val prepareAnswer: () -> Boolean = { true },
    private val prepareLegacy: (CallState) -> Boolean = { true },
) {
    private val _state = MutableStateFlow<CallState?>(null)
    val state: StateFlow<CallState?> = _state.asStateFlow()

    @Volatile private var stream: CallStream? = null
    private var starting: Job? = null
    private var clearing: Job? = null
    private var session: TelecomSession? = null
    private var keys = 0L
    private val earlyEvents = LinkedHashMap<Pair<String, Class<out CallEvent>>, CallEvent>()

    @Synchronized
    fun group(target: GroupTarget, title: String?): Boolean {
        if (_state.value?.live == true) return false
        begin(CallState(++keys, 0, true, false, CallPhase.Connecting, group = GroupCall(title))) {
            backend.group(target)
        }
        return true
    }

    @Synchronized
    fun call(peerId: Long, video: Boolean = false): Boolean {
        if (_state.value?.live == true) return false
        begin(CallState(++keys, peerId, outgoing = true, video = video, phase = CallPhase.Requesting, cameraOn = video)) {
            backend.call(peerId, video)
        }
        return true
    }

    @Synchronized
    internal fun telecomReady(key: Long, dial: (() -> CallStream)?, managed: Boolean) {
        val now = _state.value?.takeIf { it.key == key && it.live } ?: return
        if (!managed) session = null
        val admitted = now.copy(admitted = true, managed = managed)
        _state.value = admitted
        if (dial == null) return
        if (!managed && !prepareLegacy(admitted)) return end(key, CallEnd.Failed)
        val opened = runCatching(dial).getOrElse { return end(key, CallEnd.Failed) }
        stream = opened
        starting = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val id = try {
                opened.started()
            } catch (e: CancellationException) {
                throw e
            } catch (failure: Exception) {
                end(key, if (failure is CallRestricted) CallEnd.Restricted else CallEnd.Failed)
                return@launch
            }
            started(key, id)
        }
    }

    @Synchronized
    private fun started(key: Long, id: String) {
        val current = _state.value
        if (current?.key != key || !current.live) {
            if (current?.live != true || current.conversationId != id) {
                scope.launch { runCatching { backend.hangUp(id) } }
            }
            return
        }
        val waiting = earlyEvents.values.filter { it.conversationId == id }
        earlyEvents.clear()
        val ended = waiting.filterIsInstance<CallEvent.Ended>().firstOrNull()
        if (ended != null) return end(key, endOf(current, ended.reason), remote = true)
        update(key) {
            if (it.group != null) connected(it.copy(conversationId = id))
            else it.copy(conversationId = id, phase = CallPhase.Ringing)
        }
        waiting.forEach(::onEvent)
        if (current.group != null) activate(key)
    }

    @Synchronized
    fun answer() {
        val current = _state.value?.takeIf { it.phase == CallPhase.Incoming } ?: return
        session?.requestAnswer() ?: telecomAnswer(current.key, current.video)
    }

    @Synchronized
    internal fun telecomAnswer(key: Long, video: Boolean) {
        val current = _state.value?.takeIf { it.key == key && it.phase == CallPhase.Incoming } ?: return
        val id = current.conversationId ?: return
        if ((!current.managed && !prepareLegacy(current)) || !prepareAnswer()) return decline()
        val opened = runCatching { backend.answer(id) }.getOrElse { return end(current.key, CallEnd.Failed) }
        stream = opened
        if (current.muted) runCatching { opened.setMuted(true) }.getOrElse { return telecomFailed(key) }
        _state.value = current.copy(phase = CallPhase.Connecting, mediaEnabled = true, video = video)
        media.start(opened)
        starting = scope.launch {
            try {
                opened.started()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                end(current.key, CallEnd.Failed)
                return@launch
            }
            update(current.key) { if (it.phase == CallPhase.Connecting) connected(it) else it }
        }
    }

    @Synchronized
    fun decline() {
        val current = _state.value?.takeIf { it.phase == CallPhase.Incoming } ?: return
        reject(current, CallEnd.Declined)
    }

    private fun reject(current: CallState, reason: CallEnd) {
        val id = current.conversationId
        end(current.key, reason)
        if (id != null) scope.launch { runCatching { backend.reject(id) } }
    }

    @Synchronized
    fun hangUp() {
        val current = _state.value?.takeIf { it.live } ?: return
        if (current.phase == CallPhase.Incoming) return decline()
        leave(current, CallEnd.HungUp)
    }

    private fun leave(current: CallState, reason: CallEnd) {
        val id = current.conversationId
        val started = stream != null
        end(current.key, reason)
        if (started && (id != null || current.group == null)) scope.launch { runCatching { backend.hangUp(id) } }
    }

    @Synchronized
    internal fun telecomDisconnect(key: Long, reason: CallEnd? = null) {
        val now = _state.value?.takeIf { it.key == key && it.live } ?: return
        if (now.phase == CallPhase.Incoming) reject(now, reason ?: CallEnd.Declined)
        else leave(now, reason ?: CallEnd.HungUp)
    }

    @Synchronized
    internal fun telecomFailed(key: Long) {
        val now = _state.value?.takeIf { it.key == key && it.live } ?: return
        if (now.phase == CallPhase.Incoming) decline() else leave(now, CallEnd.Failed)
    }

    @Synchronized
    fun resume() {
        if (_state.value?.held == true) session?.resume()
    }

    @Synchronized
    internal fun telecomHold(key: Long): Job? {
        val now = _state.value?.takeIf { it.key == key && it.live } ?: return null
        if (now.held) return media.stopping
        if (now.phase != CallPhase.Active && !(now.phase == CallPhase.Connecting && !now.outgoing)) {
            hangUp()
            return media.stopping
        }
        update(key) {
            it.copy(held = true, mediaEnabled = false, peerFrame = false, group = it.group?.withCameras(emptySet()))
        }
        media.stop()
        runCatching { stream?.setMuted(true) }
        return media.stopping
    }

    private fun activate(key: Long) {
        session?.activate() ?: telecomActive(key, resume = false)
    }

    @Synchronized
    internal fun telecomActive(key: Long, resume: Boolean) {
        val now = _state.value?.takeIf { it.key == key && it.live && it.held == resume && !it.mediaEnabled } ?: return
        val opened = stream ?: return
        if (resume || now.muted) runCatching { opened.setMuted(now.muted) }.getOrElse { return telecomFailed(key) }
        media.start(opened)
        update(key) { it.copy(held = false, mediaEnabled = true) }
    }

    @Synchronized
    internal fun telecomMute(key: Long, muted: Boolean) {
        val now = _state.value?.takeIf { it.key == key && it.live && !it.held && it.muted != muted } ?: return
        if (stream == null) update(now.key) { it.copy(muted = muted) } else setMuted(muted)
    }

    @Synchronized
    fun setMuted(muted: Boolean) {
        val current = _state.value?.takeIf { it.live && !it.held && it.muted != muted } ?: return
        val opened = stream ?: return
        if (runCatching { opened.setMuted(muted) }.isFailure) return
        update(current.key) { it.copy(muted = muted) }
        session?.mute(muted)
    }

    @Synchronized
    fun videoFor(key: Long): CallVideo? {
        val current = state.value
        if (current?.key != key || !current.videoEnabled) return null
        return stream?.video
    }

    fun setCamera(key: Long, enabled: Boolean) = update(key) {
        val allowed = if (it.group != null) it.videoEnabled else it.live && !it.held && it.phase != CallPhase.Incoming
        if (allowed) it.copy(cameraOn = enabled) else it
    }

    fun flipCamera(key: Long) = update(key) {
        if (it.cameraOn && (it.group == null || it.videoEnabled)) it.copy(frontCamera = !it.frontCamera) else it
    }

    fun setGroupCameras(key: Long, active: Set<String>) = update(key) {
        if (it.group != null && it.videoEnabled) it.copy(group = it.group.withCameras(active)) else it
    }

    fun setPeerFrame(key: Long, visible: Boolean) = update(key) {
        if (it.group == null && it.phase == CallPhase.Active && it.mediaEnabled && it.peerMedia?.enabled != false) it.copy(peerFrame = visible) else it
    }

    @Synchronized
    fun onEvent(event: CallEvent) {
        val current = _state.value
        if (event is CallEvent.Incoming) {
            if (current?.conversationId == event.conversationId) return
            if (current?.live == true) {
                scope.launch { runCatching { backend.reject(event.conversationId) } }
                return
            }
            begin(
                CallState(
                    ++keys,
                    event.callerId,
                    outgoing = false,
                    video = event.video,
                    phase = CallPhase.Incoming,
                    conversationId = event.conversationId,
                    country = event.country,
                    inContacts = event.inContacts,
                ),
            )
            return
        }
        if (current == null || !current.live) return
        if (current.conversationId == null) {
            earlyEvents[event.conversationId to event.javaClass] = event
            if (earlyEvents.size > 24) earlyEvents.remove(earlyEvents.keys.first())
            return
        }
        if (current.conversationId != event.conversationId) return
        when (event) {
            is GroupEvent -> update(current.key) { it.copy(group = it.group?.apply(event)) }
            is CallEvent.Accepted -> if (current.outgoing && current.phase in RINGING) {
                update(current.key) { connected(it) }
                activate(current.key)
            }
            is CallEvent.Ended -> end(current.key, endOf(current, event.reason), remote = true)
            is CallEvent.PeerMuted -> update(current.key) { it.copy(peerMuted = event.muted) }
            is CallEvent.MediaChanged -> if (current.group == null && current.phase != CallPhase.Incoming) {
                update(current.key) { it.copy(peerMedia = event.media, peerFrame = it.peerFrame && event.media.enabled) }
            }
            is CallEvent.Quality -> update(current.key) { it.copy(stats = event.stats) }
            is CallEvent.Incoming -> Unit
        }
    }

    private fun connected(state: CallState) = state.copy(phase = CallPhase.Active, connectedAt = state.connectedAt ?: clock())

    private fun begin(state: CallState, dial: (() -> CallStream)? = null) {
        clearing?.cancel()
        _state.value = state.copy(admitted = telecom == null, managed = telecom != null)
        if (telecom == null) {
            telecomReady(state.key, dial, managed = false)
        } else {
            val call = TelecomSession(state, this)
            session = call
            scope.launch { call.run(telecom, dial) }
        }
    }

    @Synchronized
    private fun end(key: Long, reason: CallEnd, remote: Boolean = false) {
        if (_state.value?.key != key || _state.value?.live != true) return
        earlyEvents.clear()
        starting?.cancel()
        media.stop()
        val closing = stream
        stream = null
        update(key) {
            it.copy(phase = CallPhase.Ended, end = reason, cameraOn = false, peerMedia = null, peerFrame = false, held = false, mediaEnabled = false)
        }
        session?.end(reason, remote)
        session = null
        if (closing != null) scope.launch { runCatching { closing.close() } }
        clearing = scope.launch {
            delay(if (reason == CallEnd.Restricted) lingerMillis * RESTRICTED_LINGER_FACTOR else lingerMillis)
            _state.update { if (it?.key == key) null else it }
        }
    }

    @Synchronized
    private fun update(key: Long, change: (CallState) -> CallState) {
        val before = _state.value?.takeIf { it.key == key } ?: return
        val after = change(before)
        _state.value = after
        if (before.detectSelfSpeech != after.detectSelfSpeech) media.monitorSelfSpeech(after.detectSelfSpeech)
        if (after.live && before.videoRoute != after.videoRoute) session?.video(after.videoRoute)
    }

    private companion object {
        val RINGING = setOf(CallPhase.Requesting, CallPhase.Ringing)

        fun endOf(state: CallState, reason: String?): CallEnd = when (reason?.uppercase()) {
            "REJECTED" -> if (state.outgoing) CallEnd.Declined else CallEnd.Missed
            "BUSY" -> CallEnd.Busy
            "TIMEOUT", "MISSED" -> if (state.outgoing) CallEnd.NoAnswer else CallEnd.Missed
            "CANCELED" -> if (state.phase == CallPhase.Incoming) CallEnd.Missed else CallEnd.HungUp
            else -> if (state.phase == CallPhase.Incoming) CallEnd.Missed else CallEnd.HungUp
        }
    }
}

/** A refusal is a sentence to read, not a word: it stays on the screen longer. */
private const val RESTRICTED_LINGER_FACTOR = 3
