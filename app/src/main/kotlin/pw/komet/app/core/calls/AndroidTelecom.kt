package pw.komet.app.core.calls

import android.content.Context
import android.net.Uri
import android.os.Build
import android.telecom.DisconnectCause
import androidx.annotation.RequiresApi
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallsManager
import androidx.core.telecom.extensions.LocalCallSilenceExtension
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun disconnectCode(reason: CallEnd, remote: Boolean): Int = when (reason) {
    CallEnd.HungUp -> if (remote) DisconnectCause.REMOTE else DisconnectCause.LOCAL
    CallEnd.Declined -> DisconnectCause.REJECTED
    CallEnd.Busy -> DisconnectCause.BUSY
    CallEnd.Missed -> DisconnectCause.MISSED
    CallEnd.NoAnswer -> DisconnectCause.REMOTE
    CallEnd.Failed, CallEnd.Restricted -> DisconnectCause.ERROR
}

internal fun telecomEnd(code: Int): CallEnd? = when (code) {
    DisconnectCause.REJECTED -> CallEnd.Declined
    DisconnectCause.BUSY -> CallEnd.Busy
    DisconnectCause.MISSED -> CallEnd.Missed
    DisconnectCause.ERROR -> CallEnd.Failed
    else -> null
}

@RequiresApi(26)
private fun callType(video: Boolean): Int = if (video) {
    CallAttributesCompat.CALL_TYPE_VIDEO_CALL
} else {
    CallAttributesCompat.CALL_TYPE_AUDIO_CALL
}

@RequiresApi(26)
internal class AndroidTelecom(
    private val context: Context,
    private val router: CallAudioRouter,
    private val name: (CallState) -> String,
) : TelecomAdapter {
    private val calls by lazy {
        CallsManager(context).apply {
            registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE or CallsManager.CAPABILITY_SUPPORTS_VIDEO_CALLING)
        }
    }
    private val lifetime = Mutex()

    override fun register(): Boolean = try {
        calls
        true
    } catch (_: RuntimeException) {
        false
    }

    override suspend fun addCall(
        call: CallState,
        callbacks: TelecomCallbacks,
        run: suspend (TelecomControl) -> Unit,
    ) = lifetime.withLock {
        val address = if (call.group != null) "room-${call.key}" else "user-${call.peerId}"
        val attributes = CallAttributesCompat(
            displayName = name(call),
            address = Uri.fromParts("sip", "$address@komet.pw", null),
            direction = if (call.outgoing) CallAttributesCompat.DIRECTION_OUTGOING else CallAttributesCompat.DIRECTION_INCOMING,
            callType = callType(call.video),
            callCapabilities = CallAttributesCompat.SUPPORTS_SET_INACTIVE,
        )
        calls.addCallWithExtensions(
            attributes,
            onAnswer = { callbacks.answer(it == CallAttributesCompat.CALL_TYPE_VIDEO_CALL) },
            onDisconnect = { callbacks.disconnect(telecomEnd(it.code)) },
            onSetActive = { callbacks.active() },
            onSetInactive = { callbacks.inactive() },
        ) {
            val silence = addLocalCallSilenceExtension(initialCallSilenceState = false) { callbacks.muted(it) }
            onCall {
                val routes = launch(start = CoroutineStart.UNDISPATCHED) {
                    val enabled = CallManager.state.map { it?.key == call.key && it.mediaEnabled }.distinctUntilChanged()
                    router.followTelecom(this@onCall, call.group != null || call.video, enabled)
                }
                val mute = launch {
                    isMuted.distinctUntilChanged().collect { callbacks.muted(it) }
                }
                try {
                    run(AndroidControl(this, silence))
                } finally {
                    routes.cancel()
                    mute.cancel()
                }
            }
        }
    }

    private class AndroidControl(
        private val control: CallControlScope,
        private val silence: LocalCallSilenceExtension,
    ) : TelecomControl {
        override suspend fun answer(video: Boolean) = control.answer(callType(video)) is CallControlResult.Success

        override suspend fun activate() = control.setActive() is CallControlResult.Success

        override suspend fun mute(muted: Boolean) = silence.updateIsLocallySilenced(muted)

        override suspend fun video(video: Boolean) {
            control.requestCallType(callType(video))
        }

        override suspend fun disconnect(reason: CallEnd, remote: Boolean) {
            val code = disconnectCode(reason, remote)
            val supported = if (Build.VERSION.SDK_INT >= 34 && code == DisconnectCause.BUSY) DisconnectCause.REMOTE else code
            control.disconnect(DisconnectCause(supported))
        }
    }
}
