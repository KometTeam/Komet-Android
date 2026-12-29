package pw.komet.app.core.calls

import kolibri.sdk.CallAudio
import kolibri.sdk.CallAudioEnded
import kolibri.sdk.KolibriClient
import kolibri.sdk.KolibriException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.sdk.SdkCalls

/** Calls through the SDK's frames API: the app plays and records the audio itself. */
class SdkCallBackend(
    private val client: () -> KolibriClient?,
    private val calls: SdkCalls,
) : CallBackend {
    override fun call(userId: Long, video: Boolean): CallStream =
        SdkCallStream(active().callsCallFrames(userId, video))

    override fun answer(conversationId: String): CallStream =
        SdkCallStream(active().callsAnswerFrames(conversationId))

    override fun group(target: GroupTarget): CallStream = SdkCallStream(
        when (target) {
            is GroupTarget.Start -> active().callsGroupStartFrames(target.chatId)
            is GroupTarget.Join -> active().callsGroupJoinFrames(target.link)
        },
    )

    override suspend fun reject(conversationId: String) {
        calls.run { callsReject(conversationId) }
    }

    override suspend fun hangUp(conversationId: String?) {
        calls.run { callsHangUp(conversationId) }
    }

    private fun active(): KolibriClient = client() ?: throw ApiException(ApiError.NotConnected)
}

private class SdkCallStream(private val sdk: CallAudio) : CallStream {
    override suspend fun started(): String = try {
        sdk.operation.await().conversationId
    } catch (refusal: KolibriException) {
        if (refusal.callReason in RESTRICTED) throw CallRestricted()
        throw refusal
    }

    private companion object {
        val RESTRICTED = setOf("privacy", "user_restricted_call")
        const val AUDIO_POLL_MS = 250L
    }

    override val audio: Flow<ShortArray> = flow {
        while (true) {
            currentCoroutineContext().ensureActive()
            val block = try {
                sdk.read(AUDIO_POLL_MS)
            } catch (_: CallAudioEnded) {
                return@flow
            }
            if (block != null) emit(block.samples)
        }
    }.flowOn(Dispatchers.IO)
    override val video by lazy { CallVideo(sdk) }

    override fun write(samples: ShortArray): Boolean = sdk.write(samples, timeoutMs = 20)

    override fun setMuted(muted: Boolean) = sdk.setMuted(muted)

    override fun close() = sdk.close()
}
