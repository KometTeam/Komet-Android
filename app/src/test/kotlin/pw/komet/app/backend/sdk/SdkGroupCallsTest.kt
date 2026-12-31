package pw.komet.app.backend.sdk

import kolibri.sdk.KolibriEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.core.calls.CallDevice
import pw.komet.app.core.calls.CallEvent
import pw.komet.app.core.calls.GroupCall
import pw.komet.app.core.calls.GroupEvent
import pw.komet.app.core.calls.GroupParticipant
import pw.komet.app.core.calls.ParticipantNetwork
import pw.komet.app.core.calls.PeerMedia
import pw.komet.app.data.chats.ChatGroupCall
import pw.komet.app.data.chats.ChatListParser

class SdkGroupCallsTest {
    private val device = CallDevice("USER", "u1", 2)
    private val identity = """"kind":"USER","signaling_id":"u1","device_idx":2,"user_id":"42","is_self":false"""

    private fun signal(kind: String, data: String): SdkSignal? {
        val payload = Json.parseToJsonElement("""{"profile":"me","generation":"1",$data}""")
        return SdkEvents().read(KolibriEvent(kind, "1", payload))
    }

    private fun call(kind: String, data: String) =
        (signal("call.$kind", """"conversation_id":"room",$data""") as? SdkSignal.Call)?.event

    @Test
    fun personalCameraAndScreenAreIndependentAndMissingDataIsNotAnOffSignal() {
        for (camera in listOf(false, true)) for (screen in listOf(false, true)) {
            assertEquals(
                CallEvent.MediaChanged("room", PeerMedia(camera, screen)),
                call("peer_media_changed", """"video":$camera,"screen_sharing":$screen"""),
            )
        }
        assertNull(call("peer_media_changed", """"video":false"""))
        assertNull(signal("call.peer_media_changed", """"conversation_id":"","video":true,"screen_sharing":false"""))
    }

    @Test
    fun audioOnlyActivityMarksTheRightDeviceAndSilenceClearsAStickyDominantSpeaker() {
        val tablet = identity.replace("\"device_idx\":2", "\"device_idx\":3")
        val roster = call("participants_changed", """"participants":[{$identity},{$tablet}]""") as GroupEvent
        val activity = call("speakers_changed", """"active":[{$tablet}],"dominant":{$tablet}""") as GroupEvent
        val speaking = GroupCall("Room").apply(roster).apply(activity)
        assertEquals(setOf(device.copy(index = 3)), speaking.speaking)
        assertEquals(device.copy(index = 3), speaking.dominant)
        assertEquals(speaking, speaking.apply(activity))
        val silence = call("speakers_changed", """"active":[],"dominant":{$tablet}""") as GroupEvent
        val quiet = speaking.apply(silence)
        assertTrue(quiet.speaking.isEmpty())
        assertNull(quiet.dominant)
    }

    @Test
    fun sdkRosterSpeakingAndNetworkReferToTheSameDevice() {
        val roster = call("participants_changed", """"participants":[{$identity,"muted":true,"state":"ACTIVE"}]""")
        assertEquals(GroupEvent.Roster("room", listOf(GroupParticipant(device, 42, false, true, "ACTIVE"))), roster)
        val speaking = call("speakers_changed", """"active":[{$identity}],"dominant":{$identity}""")
        assertEquals(GroupEvent.Speakers("room", setOf(device), device), speaking)
        val network = call("participants_network", """"participants":[{$identity,"score":0.1,"bad":true,"stalled":false}]""")
        assertEquals(GroupEvent.Network("room", mapOf(device to ParticipantNetwork(0.1, true, false))), network)
        assertEquals(GroupEvent.Speakers("room", emptySet(), null), call("speakers_changed", """"active":[]"""))
        assertNull(call("participants_changed", """"participants":[{}]"""))
    }

    @Test
    fun groupSourceKeysAndNullableCameraFlagsAreIndependentOfScreenSharing() {
        val tablet = identity.replace("\"device_idx\":2", "\"device_idx\":3")
        val roster = call(
            "participants_changed",
            """"participants":[
                {$identity,"camera_key":"u1:d2:sCAMERA","video":true,"screen_sharing":false},
                {$tablet,"camera_key":"u1:d3:sCAMERA","video":false,"screen_key":"u1:d3:sSCREEN","screen_sharing":true}
            ]""",
        ) as GroupEvent.Roster
        val phone = GroupParticipant(device, 42, false, null, null, cameraKey = "u1:d2:sCAMERA")
        assertEquals(
            listOf(
                phone.copy(video = true),
                phone.copy(
                    device = device.copy(index = 3), cameraKey = "u1:d3:sCAMERA",
                    screenKey = "u1:d3:sSCREEN", screenSharing = true, video = false,
                ),
            ),
            roster.participants,
        )
        val unknown = call(
            "participants_changed",
            """"participants":[{$identity,"camera_key":" ","screen_key":"","video":null,"screen_sharing":null}]""",
        ) as GroupEvent.Roster
        assertEquals(phone.copy(cameraKey = null), unknown.participants.single())
    }

    @Test
    fun anExplicitChatChangeAdvertisesOrClearsTheRoomButAnUnrelatedChangeDoesNot() {
        fun update(room: String): JsonObject {
            val result = signal("chat.changed", """"chat":{"id":"-42","video_conversation":$room}""") as SdkSignal.Push
            val push = result.push as ServerPush.Unsupported
            assertEquals(Opcode.NOTIF_CHAT.wireValue, push.rawOpcode)
            return push.payload.getValue("chat").jsonObject
        }
        val active = update(
            """{"conversation_id":"room","join_link":"abc","started_at":"123","approx_participants":3,"preview_participant_ids":["5","7","5"],"call_type":"AUDIO"}""",
        )
        val row = ProtocolJson.decodeFromJsonElement(ChatPayload.serializer(), active).copy(type = "CHAT")
        val meta = ChatListParser.meta(row, -42, 9) { null }
        assertEquals(ChatGroupCall("room", "abc", 3, listOf(5L, 7L), 123, "AUDIO"), meta.groupCall)
        assertTrue(meta.canEnterGroupCall)
        assertEquals(JsonNull, update("null")["videoConversation"])
        assertNull(signal("chat.changed", """"chat":{"id":"-42","title":"new"}"""))
    }

    @Test
    fun onlyGroupMembersCanEnterAndAnAdminOnlyStartDoesNotBlockJoining() {
        val group = ChatPayload(type = "CHAT", options = mapOf("ONLY_ADMIN_CAN_CALL" to JsonPrimitive(true)))
        fun meta(row: ChatPayload, id: Long = -42) = ChatListParser.meta(row, id, 9) { null }
        assertFalse(meta(group).canEnterGroupCall)
        assertTrue(meta(group.copy(owner = JsonPrimitive(9))).canStartGroupCall)
        assertTrue(meta(group.copy(admins = listOf(JsonPrimitive(9)))).canStartGroupCall)
        val open = group.copy(videoConversation = Json.parseToJsonElement("""{"conversationId":"room"}"""))
        assertFalse(meta(open).canStartGroupCall)
        assertTrue(meta(open).canEnterGroupCall)
        assertFalse(meta(open.copy(status = "LEFT")).canEnterGroupCall)
        assertFalse(meta(open.copy(type = "CHANNEL")).canEnterGroupCall)
        assertFalse(meta(open.copy(type = "DIALOG")).canEnterGroupCall)
        assertFalse(meta(open, 0).canEnterGroupCall)
        assertFalse(meta(group.copy(videoConversation = Json.parseToJsonElement("""{"conversationId":"  "}"""))).canEnterGroupCall)
    }
}
