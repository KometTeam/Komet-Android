package pw.komet.app.backend.sdk

import kolibri.sdk.CallSpeaker
import kolibri.sdk.EventCallParticipantsChanged
import kolibri.sdk.EventCallParticipantsNetwork
import kolibri.sdk.EventCallSpeakersChanged
import kolibri.sdk.EventChatChanged
import kolibri.sdk.KolibriEvent
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.core.calls.CallDevice
import pw.komet.app.core.calls.GroupEvent
import pw.komet.app.core.calls.GroupParticipant
import pw.komet.app.core.calls.ParticipantNetwork

internal fun KolibriEvent.groupEvent(): GroupEvent? = runCatching {
    when (kind) {
        "call.participants_changed" -> {
            val event = decodeData(EventCallParticipantsChanged.serializer())
            GroupEvent.Roster(event.conversationId, event.participants.map {
                GroupParticipant(
                    CallDevice(it.kind, it.signalingId, it.deviceIdx),
                    it.userId?.toLongOrNull()?.takeIf { id -> id > 0 },
                    it.isSelf, it.muted, it.state,
                    cameraKey = it.cameraKey?.takeIf(String::isNotBlank),
                    screenKey = it.screenKey?.takeIf(String::isNotBlank),
                    video = it.video,
                    screenSharing = it.screenSharing == true,
                )
            })
        }
        "call.speakers_changed" -> {
            val event = decodeData(EventCallSpeakersChanged.serializer())
            GroupEvent.Speakers(event.conversationId, event.active.mapTo(HashSet()) { it.device() }, event.dominant?.device())
        }
        "call.participants_network" -> {
            val event = decodeData(EventCallParticipantsNetwork.serializer())
            GroupEvent.Network(event.conversationId, event.participants.associate {
                CallDevice(it.kind, it.signalingId, it.deviceIdx) to ParticipantNetwork(it.score, it.bad, it.stalled)
            })
        }
        else -> null
    }
}.getOrNull()?.takeIf { it.conversationId.isNotBlank() }

private fun CallSpeaker.device() = CallDevice(kind, signalingId, deviceIdx)

internal fun KolibriEvent.chatCallChange(): ServerPush? {
    val fields = (data as? JsonObject)?.get("chat") as? JsonObject ?: return null
    if ("video_conversation" !in fields) return null
    val chat = runCatching { decodeData(EventChatChanged.serializer()).chat }.getOrNull() ?: return null
    val chatId = chat.id.toLongOrNull() ?: return null
    val room = chat.videoConversation?.let { call ->
        buildJsonObject {
            put("conversationId", call.conversationId)
            put("joinLink", call.joinLink)
            put("startedAt", call.startedAt)
            put("approxParticipantsCount", call.approxParticipants)
            put("callType", call.callType)
            put("previewParticipantIds", buildJsonArray { call.previewParticipantIds?.forEach { add(it) } })
        }
    } ?: JsonNull
    val change = buildJsonObject {
        put("id", chatId)
        put("videoConversation", room)
    }
    return ServerPush.Unsupported(Opcode.NOTIF_CHAT.wireValue, buildJsonObject { put("chat", change) })
}
