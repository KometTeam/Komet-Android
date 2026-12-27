package pw.komet.app.data.calls

enum class CallStatus { Missed, Canceled, Outgoing, Incoming }

/** Consecutive calls with the same peer, status and day are already merged into [count]. */
data class CallEntry(
    val historyIds: List<String>,
    val peerId: Long,
    val status: CallStatus,
    val timeMillis: Long,
    val isGroup: Boolean = false,
) {
    val id: String get() = historyIds.first()
    val count: Int get() = historyIds.size
}
