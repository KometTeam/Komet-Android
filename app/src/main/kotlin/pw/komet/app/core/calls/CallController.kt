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

    fun stop()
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
) {
    val live: Boolean get() = phase != CallPhase.Ended
    val quality: CallQuality? get() = stats?.quality
    val peerVideo: Boolean get() = peerMedia?.enabled ?: peerFrame
    val showingVideo: Boolean get() = cameraOn || peerVideo
    val videoRoute: Boolean get() = showingVideo || (video && phase != CallPhase.Active && live)
}

/**
 * One call at a time, from the first ring to the line going quiet: what the screen, the
 * notification and the service follow. A call that ends stays [CallPhase.Ended] for
 * [lingerMillis], so its screen can say so, then the state clears.
 */
class CallController(
    private val scope: CoroutineScope,
    private val backend: CallBackend,
    private val media: CallMedia,
    private val clock: () -> Long,
    private val lingerMillis: Long = 1_500,
) {
    private val _state = MutableStateFlow<CallState?>(null)
    val state: StateFlow<CallState?> = _state.asStateFlow()

    @Volatile private var stream: CallStream? = null
    private var starting: Job? = null
    private var clearing: Job? = null
    private var keys = 0L
    private val earlyEvents = LinkedHashMap<Pair<String, Class<out CallEvent>>, CallEvent>()

    @Synchronized
    fun group(target: GroupTarget, title: String?): Boolean {
        if (_state.value?.live == true) return false
        val key = begin(CallState(++keys, 0, true, false, CallPhase.Connecting, group = GroupCall(title)))
        val opened = runCatching { backend.group(target) }.getOrElse { return end(key, CallEnd.Failed).let { true } }
        stream = opened
        starting = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val id = try {
                opened.started()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                end(key, CallEnd.Failed)
                return@launch
            }
            started(key, id, opened)
        }
        return true
    }

    @Synchronized
    private fun started(key: Long, id: String, opened: CallStream) {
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
        if (ended != null) return end(key, endOf(current, ended.reason))
        update(key) {
            if (it.group != null) connected(it.copy(conversationId = id))
            else it.copy(conversationId = id, phase = CallPhase.Ringing)
        }
        waiting.forEach(::onEvent)
        if (current.group != null) media.start(opened)
    }

    @Synchronized
    fun call(peerId: Long, video: Boolean = false): Boolean {
        if (_state.value?.live == true) return false
        val key = begin(CallState(++keys, peerId, outgoing = true, video = video, phase = CallPhase.Requesting, cameraOn = video))
        val opened = runCatching { backend.call(peerId, video) }.getOrElse { return end(key, CallEnd.Failed).let { true } }
        stream = opened
        starting = scope.launch {
            val id = try {
                opened.started()
            } catch (e: CancellationException) {
                throw e
            } catch (failure: Throwable) {
                end(key, if (failure is CallRestricted) CallEnd.Restricted else CallEnd.Failed)
                return@launch
            }
            started(key, id, opened)
        }
        return true
    }

    @Synchronized
    fun answer() {
        val current = _state.value?.takeIf { it.phase == CallPhase.Incoming } ?: return
        val id = current.conversationId ?: return
        val opened = runCatching { backend.answer(id) }.getOrElse { return end(current.key, CallEnd.Failed) }
        stream = opened
        update(current.key) { it.copy(phase = CallPhase.Connecting) }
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
        val id = current.conversationId
        end(current.key, CallEnd.Declined)
        if (id != null) scope.launch { runCatching { backend.reject(id) } }
    }

    @Synchronized
    fun hangUp() {
        val current = _state.value?.takeIf { it.live } ?: return
        if (current.phase == CallPhase.Incoming) return decline()
        val id = current.conversationId
        end(current.key, CallEnd.HungUp)
        if (id != null || current.group == null) scope.launch { runCatching { backend.hangUp(id) } }
    }

    @Synchronized
    fun setMuted(muted: Boolean) {
        val current = _state.value?.takeIf { it.live } ?: return
        val opened = stream ?: return
        if (runCatching { opened.setMuted(muted) }.isFailure) return
        update(current.key) { it.copy(muted = muted) }
    }

    @Synchronized
    fun videoFor(key: Long): CallVideo? {
        val current = state.value
        if (current?.key != key || current.group != null || current.phase != CallPhase.Active) return null
        return stream?.video
    }

    fun setCamera(key: Long, enabled: Boolean) = update(key) {
        if (it.group == null && it.live && it.phase != CallPhase.Incoming) it.copy(cameraOn = enabled) else it
    }

    fun flipCamera(key: Long) = update(key) {
        if (it.cameraOn) it.copy(frontCamera = !it.frontCamera) else it
    }

    fun setPeerFrame(key: Long, visible: Boolean) = update(key) {
        if (it.group == null && it.phase == CallPhase.Active && it.peerMedia?.enabled != false) it.copy(peerFrame = visible) else it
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
                stream?.let(media::start)
                update(current.key) { connected(it) }
            }
            is CallEvent.Ended -> end(current.key, endOf(current, event.reason))
            is CallEvent.PeerMuted -> update(current.key) { it.copy(peerMuted = event.muted) }
            is CallEvent.MediaChanged -> if (current.group == null && current.phase != CallPhase.Incoming) {
                update(current.key) { it.copy(peerMedia = event.media, peerFrame = it.peerFrame && event.media.enabled) }
            }
            is CallEvent.Quality -> update(current.key) { it.copy(stats = event.stats) }
            is CallEvent.Incoming -> Unit
        }
    }

    private fun connected(state: CallState) = state.copy(phase = CallPhase.Active, connectedAt = state.connectedAt ?: clock())

    private fun begin(state: CallState): Long {
        clearing?.cancel()
        _state.value = state
        return state.key
    }

    @Synchronized
    private fun end(key: Long, reason: CallEnd) {
        if (_state.value?.key != key || _state.value?.live != true) return
        earlyEvents.clear()
        starting?.cancel()
        media.stop()
        val closing = stream
        stream = null
        update(key) { it.copy(phase = CallPhase.Ended, end = reason, cameraOn = false, peerMedia = null, peerFrame = false) }
        if (closing != null) scope.launch { runCatching { closing.close() } }
        clearing = scope.launch {
            delay(if (reason == CallEnd.Restricted) lingerMillis * RESTRICTED_LINGER_FACTOR else lingerMillis)
            _state.update { if (it?.key == key) null else it }
        }
    }

    private inline fun update(key: Long, crossinline change: (CallState) -> CallState) {
        _state.update { if (it?.key == key) change(it) else it }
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
