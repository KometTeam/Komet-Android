package pw.komet.app.backend.sdk

import kolibri.sdk.EventCallPeerMediaChanged
import kolibri.sdk.EventChatLiveStreamChanged
import kolibri.sdk.Ksdk
import kolibri.sdk.KolibriEvent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.core.calls.CallEvent
import pw.komet.app.core.calls.PeerMedia

/** What one SDK event means to the app. */
sealed interface SdkSignal {
    data class Push(val push: ServerPush) : SdkSignal

    data class LiveStreamChanged(val generation: String, val chatId: Long, val updateTime: Long) : SdkSignal

    /** The client's state (`Ksdk.STATE_*`); [ready] once it is signed in, connected and synced. */
    data class State(val code: Int) : SdkSignal {
        val ready: Boolean get() = code == Ksdk.STATE_READY
    }

    /** Events were dropped: what is shown has to be read again, as after a reconnect. */
    data object Lost : SdkSignal

    /** The saved session is no good any more: signed out elsewhere, or the token refused. */
    data object Expired : SdkSignal

    /** Something about a call: ringing, answered, ended, the peer's microphone, the network. */
    data class Call(val event: CallEvent) : SdkSignal
}

/**
 * Turns the SDK's events into [SdkSignal]s. One packet may come as more than one event (a typed
 * one and the transport's own `packet`), and the app's decoder reads the packet, so each is
 * pushed once: by its connection generation, wire sequence and opcode. Wire sequences restart
 * with a connection, which a new generation tells.
 */
class SdkEvents {
    private val seen = LinkedHashSet<String>()

    fun read(event: KolibriEvent): SdkSignal? {
        val data = event.data as? JsonObject
        when (event.kind) {
            "chat.live_stream_changed" -> {
                val change = runCatching { event.decodeData(EventChatLiveStreamChanged.serializer()) }.getOrNull()
                    ?: return null
                val id = change.chatId.toLongOrNull()?.takeUnless { it == 0L } ?: return null
                val time = change.updateTime.toLongOrNull()?.takeIf { it >= 0L } ?: return null
                if (change.active != (time > 0) || change.generation.toULongOrNull() == null) return null
                return SdkSignal.LiveStreamChanged(change.generation, id, time)
            }
            "state.changed" -> return data?.int("state")?.let(SdkSignal::State)
            "events.lost" -> return SdkSignal.Lost
            "call.peer_media_changed" -> {
                val media = runCatching { event.decodeData(EventCallPeerMediaChanged.serializer()) }.getOrNull() ?: return null
                if (media.conversationId.isBlank()) return null
                return SdkSignal.Call(CallEvent.MediaChanged(media.conversationId, PeerMedia(media.video, media.screenSharing)))
            }
            "auth.session_ended" -> return SdkSignal.Expired
            "auth.request_rejected" ->
                return SdkSignal.Expired.takeIf { data?.get("login_token_invalid")?.jsonPrimitive?.booleanOrNull == true }
        }
        if (event.kind.startsWith("call.") && data != null) {
            return (event.groupEvent() ?: CallEvent.of(event.kind, data))?.let(SdkSignal::Call)
        }
        val packet = data?.get("packet") as? JsonObject
        if (packet != null) {
            val key = listOf(data.text("generation"), packet.text("sequence"), packet.text("opcode")).joinToString(":")
            if (!seen.add(key)) return null
            if (seen.size > REMEMBERED) seen.remove(seen.first())
        }
        return SdkPushes.of(event)?.let(SdkSignal::Push)
    }

    private fun JsonObject.int(name: String) = get(name)?.jsonPrimitive?.intOrNull

    private fun JsonObject.text(name: String) = get(name)?.jsonPrimitive?.contentOrNull.orEmpty()

    private companion object {
        const val REMEMBERED = 512
    }
}
