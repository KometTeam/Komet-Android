package pw.komet.app.core.calls

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

sealed interface CallEvent {
    val conversationId: String

    data class Incoming(
        override val conversationId: String,
        val callerId: Long,
        val video: Boolean,
        val country: String? = null,
        val inContacts: Boolean? = null,
    ) : CallEvent

    data class Accepted(override val conversationId: String) : CallEvent

    data class Ended(override val conversationId: String, val reason: String?) : CallEvent

    data class PeerMuted(override val conversationId: String, val muted: Boolean) : CallEvent

    data class MediaChanged(override val conversationId: String, val media: PeerMedia) : CallEvent

    data class Quality(override val conversationId: String, val stats: CallStats) : CallEvent

    companion object {
        fun of(kind: String, data: JsonObject): CallEvent? {
            val id = data.text("conversation_id") ?: return null
            return when (kind) {
                "call.incoming" -> data.text("caller_id")?.toLongOrNull()?.let { caller ->
                    Incoming(
                        id,
                        caller,
                        data.text("call_type").equals("VIDEO", ignoreCase = true),
                        country = data.text("country"),
                        inContacts = data["is_contact"]?.jsonPrimitive?.booleanOrNull,
                    )
                }
                "call.accepted" -> Accepted(id)
                "call.ended" -> Ended(id, data.text("reason"))
                "call.peer_mute_changed" -> data["muted"]?.jsonPrimitive?.booleanOrNull?.let { PeerMuted(id, it) }
                "call.network_quality" -> (data["quality"] as? JsonObject)?.let(CallStats::of)?.let { Quality(id, it) }
                else -> null
            }
        }

        internal fun JsonObject.text(name: String) = get(name)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
    }
}

data class PeerMedia(val camera: Boolean, val screenSharing: Boolean) {
    val enabled: Boolean get() = camera || screenSharing
}

/** How the network treats the call over the last couple of seconds (`call.network_quality`). */
data class CallStats(
    val quality: CallQuality,
    val rttMs: Long? = null,
    val lossPercent: Double? = null,
    val jitterMs: Double? = null,
    val receiveKbps: Long? = null,
    val sendKbps: Long? = null,
    val availableSendKbps: Long? = null,
    val limitedBy: String? = null,
) {
    companion object {
        fun of(data: JsonObject): CallStats? {
            val level = data["level"]?.jsonPrimitive?.contentOrNull ?: return null
            fun number(name: String) = data[name]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
            return CallStats(
                quality = CallQuality.of(level),
                rttMs = number("rtt_ms")?.toLong(),
                lossPercent = number("loss_percent"),
                jitterMs = number("jitter_ms"),
                receiveKbps = number("recv_kbps")?.toLong(),
                sendKbps = number("send_kbps")?.toLong(),
                availableSendKbps = number("available_send_kbps")?.toLong(),
                limitedBy = data["limited_by"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() },
            )
        }
    }
}

enum class CallQuality {
    Good, Fair, Poor;

    companion object {
        fun of(level: String): CallQuality = when (level.lowercase()) {
            "bad", "poor" -> Poor
            "medium", "fair", "average" -> Fair
            else -> Good
        }
    }
}
