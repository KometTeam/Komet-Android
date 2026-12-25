package pw.komet.app.data.calls

enum class CallStatus { Missed, Canceled, Outgoing, Incoming }

/** Consecutive calls with the same peer, status and day are already merged into [count]. */
data class CallEntry(
    val id: String,
    val peerId: Long,
    val status: CallStatus,
    val timeMillis: Long,
    val count: Int = 1,
    val isGroup: Boolean = false,
)
