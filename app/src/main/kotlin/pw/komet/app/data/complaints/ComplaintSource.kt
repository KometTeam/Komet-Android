package pw.komet.app.data.complaints

import pw.komet.app.backend.sdk.SdkCalls

/** The reasons by `typeId`, a report, and the history probe behind the block's offer; failures are thrown. */
interface ComplaintSource {
    suspend fun reasons(): Map<Int, List<ComplaintReason>>

    suspend fun send(target: ComplaintTarget, reasonId: Int, ids: List<Long>, parentId: Long?): Boolean

    /** Whether [chatId] holds a message older than [cutoff]. */
    suspend fun hasOlder(chatId: Long, cutoff: Long): Boolean
}

/**
 * The same through the SDK. Its report takes the kinds 2…6; a story is reported through the
 * stories' own call, which names the owner (the report's parent) and the story.
 */
class SdkComplaints(private val sdk: SdkCalls) : ComplaintSource {
    override suspend fun reasons(): Map<Int, List<ComplaintReason>> =
        sdk.run { complaintsReasons() }.groups.associate { group ->
            group.typeId.toInt() to group.reasons.map { ComplaintReason(it.id.toInt(), it.title) }
        }

    override suspend fun send(target: ComplaintTarget, reasonId: Int, ids: List<Long>, parentId: Long?): Boolean {
        if (target == ComplaintTarget.STORY) {
            sdk.run { storiesReport(parentId ?: 0L, ids.single(), reasonId) }
            return true
        }
        return sdk.run { complaintsSend(target.typeId, reasonId, ids.toLongArray(), parentId ?: 0L) }.success
    }

    override suspend fun hasOlder(chatId: Long, cutoff: Long): Boolean =
        sdk.run { messagesHistory(chatId, cutoff, 1) }.items.any { (it.time?.toLongOrNull() ?: 0L) in 1 until cutoff }
}
