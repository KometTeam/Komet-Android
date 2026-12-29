package pw.komet.app.data.chats

import androidx.room.withTransaction
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.Serializable
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire
import pw.komet.app.core.coroutines.surviving
import pw.komet.app.core.database.HistoryPosition
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put

internal data class HistoryHead(val time: Long, val id: String) {
    companion object {
        private const val MAX_HEADS = 500
        private val unavailable = setOf("HIDDEN", "REMOVED", "LEFT", "CLOSED")

        fun from(chats: List<ChatPayload>) = append(emptyMap(), chats)

        fun append(previous: Map<Long, HistoryHead>, chats: List<ChatPayload>): Map<Long, HistoryHead> {
            if (previous.size >= MAX_HEADS) return previous
            return buildMap {
                putAll(previous)
                for (chat in chats) {
                    if (size >= MAX_HEADS) break
                    if (chat.status in unavailable) continue
                    val id = chat.resolvedIdOrNull ?: continue
                    val last = chat.lastMessage ?: continue
                    if (last.resolvedTime <= 0 || last.status == "REMOVED") continue
                    put(id, HistoryHead(last.resolvedTime, last.resolvedId ?: continue))
                }
            }
        }
    }
}

@Serializable
internal data class HistoryCursor(val from: Long, val through: Long) {
    fun encode(): String = ProtocolJson.encodeToString(serializer(), this)

    fun after(page: HistoryPage): HistoryCursor? {
        require(page.next in from..through)
        return when (page.status) {
            "complete" -> null
            "page_limit", "timestamp_boundary" -> copy(from = page.next)
            else -> error("Unknown history status")
        }
    }

    companion object {
        fun plan(position: HistoryPosition, head: HistoryHead): HistoryCursor? {
            val newest = position.newest?.takeIf { it > 0 } ?: return null
            val saved = position.cursor?.let { runCatching { ProtocolJson.decodeFromString(serializer(), it) }.getOrNull() }
            if (saved != null && saved.from in 1..newest && saved.from <= saved.through && saved.through <= head.time) {
                return saved
            }
            if (newest > head.time || newest == head.time && head.id == position.newestId) return null
            return HistoryCursor(newest, head.time)
        }
    }
}

internal data class HistoryPage(val rows: List<ContentMessagePayload>, val next: Long, val status: String)

internal fun interface CatchUpSource {
    suspend fun page(chatId: Long, cursor: HistoryCursor, seen: LongArray): HistoryPage
}

internal class SdkCatchUp(private val sdk: SdkCalls) : CatchUpSource {
    override suspend fun page(chatId: Long, cursor: HistoryCursor, seen: LongArray): HistoryPage {
        val batch = sdk.run { messagesCatchUp(chatId, cursor.from, cursor.through, 1, seen) }
        check(batch.chatId.toLongOrNull() == chatId)
        return HistoryPage(batch.items.map(SdkWire::message), batch.nextFromTime.toLong(), batch.status)
    }
}

internal class HistoryCatchUp(
    private val accountId: Long,
    private val database: KometDatabase,
    private val gaps: HistoryGapStore,
    private val source: CatchUpSource,
    private val outbox: OutboxRepository? = null,
    private val openChat: () -> Long?,
) {
    private val messages = database.messages()
    private val sync = database.syncState()

    suspend fun follow(authorized: StateFlow<Boolean>, heads: StateFlow<Map<Long, HistoryHead>>) {
        authorized.collectLatest { ready ->
            if (!ready) return@collectLatest
            val checked = mutableMapOf<Long, HistoryHead>()
            var remaining = MAX_CHATS
            heads.collect { latest ->
                if (remaining == 0) return@collect
                val changed = latest.filter { (id, head) -> id != openChat() && checked[id] != head }
                if (changed.isEmpty()) return@collect
                checked.putAll(changed)
                val positions = surviving("stored history positions") {
                    messages.historyPositions(accountId, changed.keys.toList(), SyncKeys.HISTORY_CURSOR_PREFIX)
                } ?: return@collect
                val ordered = positions.sortedWith(
                    compareByDescending<HistoryPosition> { it.cursor != null }
                        .thenByDescending { changed.getValue(it.chatId).time },
                )
                for (position in ordered) {
                    if (remaining == 0) break
                    val head = changed.getValue(position.chatId)
                    val cursor = HistoryCursor.plan(position, head) ?: continue
                    remaining--
                    surviving("message catch-up") { recover(position.chatId, cursor, head) }
                }
            }
        }
    }

    internal suspend fun recover(chatId: Long, start: HistoryCursor, head: HistoryHead) {
        val key = SyncKeys.historyCursor(chatId)
        var cursor = start
        repeat(MAX_PAGES) {
            if (chatId == openChat()) return
            val seen = database.withTransaction {
                val ids = messages.idsAt(accountId, chatId, cursor.from)
                if (ids.isEmpty()) return@withTransaction null
                if (cursor.from == head.time && head.id in ids && sync.value(accountId, key) == null) {
                    return@withTransaction null
                }
                sync.put(accountId, key, cursor.encode())
                ids.mapNotNull(String::toLongOrNull).toLongArray()
            } ?: return
            val page = source.page(chatId, cursor, seen)
            currentCoroutineContext().ensureActive()
            val next = cursor.after(page)
            val rows = page.rows.map { message ->
                check(message.resolvedTime in cursor.from..page.next)
                checkNotNull(ChatEntityMapper.toMessageEntity(message, accountId, chatId))
            }
            suspend fun commitPage() = database.withTransaction {
                if (chatId == openChat() || sync.value(accountId, key) != cursor.encode()) return@withTransaction false
                if (messages.idsAt(accountId, chatId, cursor.from).isEmpty()) return@withTransaction false
                val covered = next?.from ?: cursor.through
                val following = if (cursor.from < Long.MAX_VALUE) {
                    messages.firstFrom(accountId, chatId, cursor.from + 1)?.time
                } else null
                if (rows.isNotEmpty()) messages.insertMissing(rows)
                gaps.change(chatId) { previous ->
                    val rest = HistoryGap.cover(previous, cursor.from, covered)
                    if (following != null && following > covered && rest.none { it.tailTime == following }) {
                        rest + HistoryGap(page.next, following)
                    } else rest
                }
                if (next == null) sync.remove(accountId, key) else sync.put(accountId, key, next.encode())
                true
            }
            val committed = outbox?.storeHistory(chatId, page.rows, ::commitPage) ?: commitPage()
            if (!committed) return
            cursor = when {
                next != null && page.status == "page_limit" && next.from > cursor.from -> next
                next == null && cursor.through < head.time -> HistoryCursor(page.next, head.time)
                else -> return
            }
        }
    }

    private companion object {
        const val MAX_CHATS = 12
        const val MAX_PAGES = 2
    }
}
