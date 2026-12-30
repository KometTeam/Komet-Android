package pw.komet.app.core.calls

sealed interface GroupTarget {
    data class Start(val chatId: Long) : GroupTarget
    data class Join(val link: String) : GroupTarget
}

data class CallDevice(val kind: String, val signalingId: String, val index: Long)

data class GroupParticipant(
    val device: CallDevice,
    val userId: Long?,
    val self: Boolean,
    val muted: Boolean?,
    val state: String?,
    val cameraKey: String? = null,
    val screenKey: String? = null,
    val camera: Boolean = false,
    val screenSharing: Boolean = false,
)

data class ParticipantNetwork(val score: Double, val bad: Boolean, val stalled: Boolean)

sealed interface GroupEvent : CallEvent {
    data class Roster(
        override val conversationId: String,
        val participants: List<GroupParticipant>,
    ) : GroupEvent

    data class Speakers(
        override val conversationId: String,
        val active: Set<CallDevice>,
        val dominant: CallDevice?,
    ) : GroupEvent

    data class Network(
        override val conversationId: String,
        val participants: Map<CallDevice, ParticipantNetwork>,
    ) : GroupEvent
}

data class GroupCall(
    val title: String?,
    val participants: List<GroupParticipant> = emptyList(),
    val speaking: Set<CallDevice> = emptySet(),
    val dominant: CallDevice? = null,
    val network: Map<CallDevice, ParticipantNetwork> = emptyMap(),
    val remoteVideo: Boolean = participants.any { !it.self && (it.camera || it.screenSharing) },
    private val observedCameras: Map<CallDevice, String> = emptyMap(),
) {
    fun apply(event: GroupEvent): GroupCall = when (event) {
        is GroupEvent.Roster -> {
            val roster = event.participants.distinctBy { it.device }
            val devices = roster.mapTo(HashSet()) { it.device }
            val updated = GroupCall(
                title = title,
                participants = roster,
                speaking = speaking.intersect(devices),
                dominant = dominant?.takeIf { it in devices },
                network = network.filterKeys { it in devices },
            )
            if (observedCameras.isEmpty()) updated
            else updated.withCameras { device, key -> observedCameras[device] == key }
        }
        is GroupEvent.Speakers -> copy(speaking = event.active, dominant = event.dominant?.takeIf { it in event.active })
        is GroupEvent.Network -> copy(network = event.participants)
    }

    internal fun withCameras(active: Set<String>): GroupCall {
        if (observedCameras.isEmpty() && active.isEmpty()) return this
        return withCameras { _, key -> key in active }
    }

    private inline fun withCameras(active: (CallDevice, String) -> Boolean): GroupCall {
        val cameras = mutableMapOf<CallDevice, String>()
        val roster = participants.map { member ->
            val key = member.cameraKey
            when {
                !member.self && key != null && active(member.device, key) -> {
                    cameras[member.device] = key
                    if (member.camera) member else member.copy(camera = true)
                }
                member.device in observedCameras -> member.copy(camera = false)
                else -> member
            }
        }
        if (cameras == observedCameras) return this
        return GroupCall(title, roster, speaking, dominant, network, observedCameras = cameras)
    }
}

data class OngoingCall(
    val key: Long,
    val peerId: Long,
    val group: Boolean,
    val title: String?,
    val phase: CallPhase,
    val connectedAt: Long?,
    val muted: Boolean,
    val video: Boolean,
    val held: Boolean = false,
)

internal fun ongoingCall(state: CallState?, inFront: Boolean): OngoingCall? {
    if (state == null || !state.live || !state.admitted || inFront) return null
    return OngoingCall(
        state.key, state.peerId, state.group != null, state.group?.title, state.phase, state.connectedAt, state.muted, state.videoRoute, state.held,
    )
}
