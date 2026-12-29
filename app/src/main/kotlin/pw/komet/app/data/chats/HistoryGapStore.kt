package pw.komet.app.data.chats

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put

/**
 * A hole in the stored history: everything at or below [edgeTime] and everything at or
 * above [tailTime] is stored, the span between them is not. [tailTime] moves down towards
 * [edgeTime] as the hole is filled, because the reader walks into it from the newer side.
 */
@Serializable
data class HistoryGap(val edgeTime: Long, val tailTime: Long) {
    val closed: Boolean get() = edgeTime >= tailTime

    companion object {
        fun cover(gaps: List<HistoryGap>, from: Long, through: Long): List<HistoryGap> =
            gaps.flatMap { gap ->
                if (gap.edgeTime >= through || gap.tailTime <= from) listOf(gap)
                else listOf(HistoryGap(gap.edgeTime, from), HistoryGap(through, gap.tailTime)).filterNot { it.closed }
            }

        /**
         * The hole the newest page leaves behind it when it was taken after a while away: a
         * full page whose oldest message is still newer than the newest one stored before
         * means more arrived than one page holds, and what lies between is missing. A page
         * that is not full reaches the start of the chat, and one that overlaps the store
         * joins up with it — neither leaves a hole.
         */
        fun behindLatestPage(newestStored: Long?, pageTimes: List<Long>, pageSize: Int): HistoryGap? {
            if (newestStored == null || pageTimes.size < pageSize) return null
            val oldestFetched = pageTimes.minOrNull() ?: return null
            if (oldestFetched <= newestStored) return null
            return HistoryGap(edgeTime = newestStored, tailTime = oldestFetched)
        }
    }
}

/**
 * Room is the cache, so a hole that is forgotten renders as continuous history: the list
 * would jump across weeks with nothing saying anything is missing. Holes therefore
 * outlive the screen and the process.
 */
class HistoryGapStore(
    private val accountId: Long,
    private val database: KometDatabase,
) {
    fun observe(chatId: Long): Flow<List<HistoryGap>> =
        database.syncState().observeValue(accountId, key(chatId)).distinctUntilChanged().map(::decode)

    suspend fun gaps(chatId: Long): List<HistoryGap> = decode(database.syncState().value(accountId, key(chatId)))

    private fun decode(stored: String?): List<HistoryGap> {
        if (stored == null) return emptyList()
        return runCatching {
            ProtocolJson.decodeFromString(GapList.serializer(), stored).gaps
        }.getOrDefault(emptyList())
    }

    suspend fun change(chatId: Long, transform: (List<HistoryGap>) -> List<HistoryGap>): List<HistoryGap> =
        database.withTransaction {
            val previous = gaps(chatId)
            val open = transform(previous).filterNot { it.closed }.distinctBy { it.edgeTime }.sortedBy { it.edgeTime }
            if (previous != open) {
                database.syncState().put(
                    accountId,
                    key(chatId),
                    ProtocolJson.encodeToString(GapList.serializer(), GapList(open)),
                )
            }
            open
        }

    suspend fun clear(chatId: Long, through: Long? = null) = database.withTransaction {
        database.syncState().remove(accountId, SyncKeys.historyCursor(chatId))
        if (through == null) {
            database.messages().clearChat(accountId, chatId)
            database.syncState().remove(accountId, key(chatId))
        } else {
            database.messages().clearChatUpTo(accountId, chatId, through)
            change(chatId) { previous -> previous.filter { it.edgeTime > through } }
        }
    }

    @Serializable
    private data class GapList(val gaps: List<HistoryGap> = emptyList())

    private fun key(chatId: Long) = "$PREFIX$chatId"

    private companion object {
        const val PREFIX = "chat_gaps_"
    }
}
