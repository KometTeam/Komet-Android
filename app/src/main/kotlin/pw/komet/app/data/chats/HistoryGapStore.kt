package pw.komet.app.data.chats

import kotlinx.serialization.Serializable
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.core.database.KometDatabase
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
    suspend fun gaps(chatId: Long): List<HistoryGap> {
        val stored = database.syncState().value(accountId, key(chatId)) ?: return emptyList()
        return runCatching {
            ProtocolJson.decodeFromString(GapList.serializer(), stored).gaps
        }.getOrDefault(emptyList())
    }

    suspend fun save(chatId: Long, gaps: List<HistoryGap>) {
        val open = gaps.filterNot { it.closed }
        database.syncState().put(
            accountId,
            key(chatId),
            ProtocolJson.encodeToString(GapList.serializer(), GapList(open)),
        )
    }

    @Serializable
    private data class GapList(val gaps: List<HistoryGap> = emptyList())

    private fun key(chatId: Long) = "$PREFIX$chatId"

    private companion object {
        const val PREFIX = "chat_gaps_"
    }
}
