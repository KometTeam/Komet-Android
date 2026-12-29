package pw.komet.app.core.calls

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

internal interface TelecomAdapter {
    fun register(): Boolean = true

    suspend fun addCall(
        call: CallState,
        callbacks: TelecomCallbacks,
        run: suspend (TelecomControl) -> Unit,
    )
}

internal interface TelecomCallbacks {
    fun answer(video: Boolean)
    fun disconnect(reason: CallEnd? = null)
    fun active()
    suspend fun inactive()
    fun muted(muted: Boolean)
}

internal interface TelecomControl {
    suspend fun answer(video: Boolean): Boolean
    suspend fun activate(): Boolean
    suspend fun mute(muted: Boolean)
    suspend fun video(video: Boolean)
    suspend fun disconnect(reason: CallEnd, remote: Boolean)
}

internal class TelecomSession(
    private val initial: CallState,
    private val controller: CallController,
) : TelecomCallbacks {
    private sealed interface Request {
        data object Answer : Request
        data object Activate : Request
        data object Resume : Request
        data class Type(val video: Boolean) : Request
        data class Mute(val muted: Boolean) : Request
        data class End(val reason: CallEnd, val remote: Boolean) : Request
    }

    private val key = initial.key
    private val requests = Channel<Request>(Channel.UNLIMITED)
    @Volatile private var disconnected = false

    fun requestAnswer() { requests.trySend(Request.Answer) }
    fun activate() { requests.trySend(Request.Activate) }
    fun resume() { requests.trySend(Request.Resume) }
    fun mute(muted: Boolean) { requests.trySend(Request.Mute(muted)) }
    fun video(video: Boolean) { requests.trySend(Request.Type(video)) }

    fun end(reason: CallEnd, remote: Boolean) {
        requests.trySend(Request.End(reason, remote))
        requests.close()
    }

    override fun answer(video: Boolean) = controller.telecomAnswer(key, video)

    override fun disconnect(reason: CallEnd?) {
        disconnected = true
        controller.telecomDisconnect(key, reason)
    }

    override fun active() = controller.telecomActive(key, resume = true)

    override suspend fun inactive() {
        val stopping = controller.telecomHold(key) ?: return
        withTimeoutOrNull(HOLD_MS) { stopping.join() }
    }

    override fun muted(muted: Boolean) = controller.telecomMute(key, muted)

    suspend fun run(adapter: TelecomAdapter, dial: (() -> CallStream)?) {
        if (!adapter.register()) {
            controller.telecomReady(key, dial, managed = false)
            requests.close()
            return
        }
        try {
            adapter.addCall(initial, this) { control ->
                controller.telecomReady(key, dial, managed = true)
                for (request in requests) {
                    if (disconnected) break
                    if (request is Request.End) {
                        control.disconnect(request.reason, request.remote)
                        break
                    }
                    val now = controller.state.value?.takeIf { it.key == key && it.live } ?: continue
                    when (request) {
                        Request.Answer -> if (now.phase == CallPhase.Incoming) {
                            if (withTimeoutOrNull(TRANSACTION_MS) { control.answer(now.video) } == true) answer(now.video)
                            else controller.telecomFailed(key)
                        }
                        Request.Activate -> if (now.phase == CallPhase.Active && !now.held && !now.mediaEnabled) {
                            if (withTimeoutOrNull(TRANSACTION_MS) { control.activate() } == true) {
                                controller.telecomActive(key, resume = false)
                            } else controller.telecomFailed(key)
                        }
                        Request.Resume -> if (now.held && withTimeoutOrNull(TRANSACTION_MS) { control.activate() } == true) active()
                        is Request.Mute -> if (now.muted == request.muted) control.mute(request.muted)
                        is Request.Type -> if (now.videoRoute == request.video) {
                            withTimeoutOrNull(TRANSACTION_MS) { control.video(request.video) }
                        }
                        is Request.End -> Unit
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        } finally {
            controller.telecomFailed(key)
            requests.close()
        }
    }

    private companion object {
        const val TRANSACTION_MS = 5_000L
        const val HOLD_MS = 2_000L
    }
}
