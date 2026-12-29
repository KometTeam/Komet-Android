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
) {
    fun apply(event: GroupEvent): GroupCall = when (event) {
        is GroupEvent.Roster -> {
            val roster = event.participants.distinctBy { it.device }
            val devices = roster.mapTo(HashSet()) { it.device }
            copy(
                participants = roster,
                speaking = speaking.intersect(devices),
                dominant = dominant?.takeIf { it in devices },
                network = network.filterKeys { it in devices },
            )
        }
        is GroupEvent.Speakers -> copy(speaking = event.active, dominant = event.dominant?.takeIf { it in event.active })
        is GroupEvent.Network -> copy(network = event.participants)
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
