package pw.komet.app.data.chats

import android.os.SystemClock
import kolibri.sdk.LiveStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal class LiveStreamRepository(
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val fetch: suspend (LongArray) -> List<LiveStream>,
) {
    private data class Status(val updateTime: Long, val liveUntil: Long)

    private val viewers = MutableStateFlow<Map<Any, Long>>(emptyMap())
    private val statuses = MutableStateFlow<Map<Long, Status>>(emptyMap())

    fun isLive(chatId: Long): Flow<Boolean> = channelFlow {
        if (chatId == 0L) {
            send(false)
            return@channelFlow
        }
        val viewer = Any()
        viewers.update { it + (viewer to chatId) }
        try {
            statuses.map { it[chatId]?.liveUntil ?: 0L }.distinctUntilChanged().collectLatest { until ->
                val remaining = until - clock()
                if (remaining > 0) {
                    send(true)
                    delay(remaining)
                }
                send(false)
            }
        } finally {
            viewers.update { it - viewer }
        }
    }.distinctUntilChanged()

    suspend fun follow(authorized: StateFlow<Boolean>) {
        authorized.collectLatest { ready ->
            if (!ready) return@collectLatest
            val nextCheck = mutableMapOf<Long, Long>()
            while (true) {
                val visible = viewers.first { it.isNotEmpty() }
                val wait = visible.values.minOf { nextCheck[it] ?: 0L } - clock()
                if (wait > 0L) {
                    withTimeoutOrNull(wait) { viewers.first { it != visible } }
                    continue
                }
                delay(BATCH_MILLIS)
                val now = clock()
                val due = viewers.value.values.filterTo(mutableSetOf()) { (nextCheck[it] ?: 0L) <= now }
                if (due.isEmpty()) continue
                val rows = try {
                    fetch(due.toLongArray())
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    emptyList()
                }
                val received = clock()
                due.forEach { nextCheck[it] = received + REFRESH_MILLIS }
                if (rows.isNotEmpty()) apply(rows, due, received)
            }
        }
    }

    private fun apply(rows: List<LiveStream>, requested: Set<Long>, received: Long) {
        val updated = statuses.value.toMutableMap()
        for (row in rows) {
            val id = row.chatId.toLongOrNull() ?: continue
            val time = row.updateTime.toLongOrNull() ?: continue
            if (id !in requested || time < (updated[id]?.updateTime ?: Long.MIN_VALUE)) continue
            val flag = row.media.video?.get("live") as? JsonPrimitive ?: continue
            val live = flag.takeUnless { it.isString }?.booleanOrNull ?: continue
            updated[id] = Status(time, if (live) received + STALE_MILLIS else 0L)
        }
        statuses.value = updated
    }

    private companion object {
        const val BATCH_MILLIS = 500L
        const val REFRESH_MILLIS = 60_000L
        const val STALE_MILLIS = 3 * REFRESH_MILLIS
    }
}
