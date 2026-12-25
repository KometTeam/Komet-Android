package pw.komet.app.data.complaints

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.backend.protocol.ComplainReasonsResponse
import kotlin.coroutines.cancellation.CancellationException

data class ComplaintReason(val id: Int, val title: String)

/** What a report is about, by the server's `typeId`. */
enum class ComplaintTarget(val typeId: Int) {
    CHANNEL(2),
    DIALOG_MESSAGE(3),
    GROUP_MESSAGE(4),
    CHANNEL_MESSAGE(5),
    USER(6),
    STORY(9),
    ;

    companion object {
        /** A message is reported under its chat's kind, as the original's `_complaintTypeId`. */
        fun messageIn(chatType: String?): ComplaintTarget = when (chatType) {
            "CHANNEL" -> CHANNEL_MESSAGE
            "CHAT" -> GROUP_MESSAGE
            else -> DIALOG_MESSAGE
        }
    }
}

/**
 * Reports, the original's `ComplaintsModule`: COMPLAIN_REASONS_GET (162) `{complainSync: 0}`
 * lists the reasons per `typeId` once per account (they do not change within a session), and
 * COMPLAIN (161) `{reasonId, typeId, ids, parentId?}` sends one, `{success: true}` meaning it
 * was taken.
 */
class ComplaintRepository(
    private val source: ComplaintSource,
    private val olderThan: suspend (chatId: Long, cutoff: Long) -> Boolean? = { chatId, cutoff -> quietly { source.hasOlder(chatId, cutoff) } },
    private val storedOldest: suspend (chatId: Long) -> Long? = { null },
) {
    private val lock = Mutex()
    private var reasons: Map<Int, List<ComplaintReason>>? = null

    /** The reasons for [target]; a kind the server does not list falls back to the first that has any. */
    suspend fun reasonsFor(target: ComplaintTarget): List<ComplaintReason> {
        val all = all()
        if (target == ComplaintTarget.STORY) return all[target.typeId].orEmpty()
        return ComplaintReasons.pick(all, target.typeId)
    }

    suspend fun send(target: ComplaintTarget, reasonId: Int, ids: List<Long>, parentId: Long? = null): Boolean =
        quietly { source.send(target, reasonId, ids, parentId) } == true

    /**
     * Whether blocking [chatId]'s person should offer to report them (owner's rule, not the
     * original's): only when the conversation is younger than a day. The server is asked for one
     * message from before that day; without an answer the stored history decides, and with
     * neither the report is not offered — the block alone is never wrong.
     */
    suspend fun offeredAfterBlock(chatId: Long, now: Long = System.currentTimeMillis()): Boolean {
        val cutoff = now - BlockReport.WINDOW_MILLIS
        val older = olderThan(chatId, cutoff)
        return BlockReport.offered(older, storedOldest(chatId), cutoff)
    }

    private suspend fun all(): Map<Int, List<ComplaintReason>> = lock.withLock {
        reasons?.let { return it }
        val loaded = quietly { source.reasons() } ?: return emptyMap()
        if (loaded.isNotEmpty()) reasons = loaded
        loaded
    }
}

object BlockReport {
    const val WINDOW_MILLIS = 24L * 60 * 60 * 1000

    /** [serverHasOlder] wins; when the server did not answer, the oldest stored message decides. */
    fun offered(serverHasOlder: Boolean?, storedOldest: Long?, cutoff: Long): Boolean = when (serverHasOlder) {
        true -> false
        false -> true
        null -> storedOldest != null && storedOldest >= cutoff
    }
}

private suspend fun <T> quietly(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

object ComplaintReasons {
    fun parse(answer: ComplainReasonsResponse): Map<Int, List<ComplaintReason>> =
        answer.complains.associate { group ->
            group.typeId to group.reasons
                .filter { it.reasonId != 0 }
                .map { ComplaintReason(it.reasonId, it.reasonTitle.orEmpty()) }
        }

    fun pick(all: Map<Int, List<ComplaintReason>>, typeId: Int): List<ComplaintReason> =
        all[typeId]?.takeIf { it.isNotEmpty() } ?: all.values.firstOrNull { it.isNotEmpty() }.orEmpty()
}
