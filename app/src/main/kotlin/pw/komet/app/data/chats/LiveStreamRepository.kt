package pw.komet.app.data.chats

import kolibri.sdk.Chat
import kolibri.sdk.ChatListSnapshot
import kolibri.sdk.ChatPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.sdk.SdkSignal

internal class LiveStreamRepository(
    private val currentList: suspend () -> ChatListSnapshot,
    private val fetch: suspend (Long) -> Chat,
) {
    private class Sync(val generation: String?, val loginIds: Set<Long> = emptySet())

    private data class State(
        val sync: Sync = Sync(null),
        val markers: Map<Long, Long> = emptyMap(),
        val confirmed: Set<Long> = emptySet(),
    )

    private val viewers = MutableStateFlow<Map<Any, Long>>(emptyMap())
    private val state = MutableStateFlow(State())

    fun isLive(chatId: Long): Flow<Boolean> = flow {
        if (chatId == 0L) {
            emit(false)
            return@flow
        }
        val viewer = Any()
        viewers.update { it + (viewer to chatId) }
        try {
            emitAll(state.map { (it.markers[chatId] ?: 0L) > 0L })
        } finally {
            viewers.update { it - viewer }
        }
    }.distinctUntilChanged()

    fun applyLogin(generation: String, page: ChatPage) {
        val login = markers(page)
        val sync = Sync(generation, login.keys)
        state.update { State(sync, it.markers + login) }
    }

    fun applyPage(page: ChatPage) {
        val rows = markers(page)
        if (rows.isNotEmpty()) confirm(state.value.sync, rows)
    }

    fun onSignal(signal: SdkSignal) {
        when (signal) {
            SdkSignal.Lost -> state.update { State(Sync(it.sync.generation), it.markers) }
            is SdkSignal.LiveStreamChanged -> state.update {
                if (it.sync.generation != null && signal.generation != it.sync.generation) it
                else it.copy(
                    markers = it.markers + (signal.chatId to signal.updateTime),
                    confirmed = it.confirmed + signal.chatId,
                )
            }
            else -> Unit
        }
    }

    suspend fun follow(authorized: StateFlow<Boolean>) {
        combine(authorized, state) { ready, value -> value.sync.takeIf { ready } }
            .distinctUntilChanged()
            .collectLatest { sync ->
                if (sync == null) return@collectLatest
                val current = try {
                    currentList()
                } catch (_: ApiException) {
                    null
                }
                val rows = current?.takeIf { sync.generation == null || it.generation == sync.generation }
                    ?.items.orEmpty().mapNotNull { marker(it.id, it.liveStreamUpdateTime) }.toMap()
                confirm(sync, rows, sync.loginIds)
                resolveMissing(sync)
            }
    }

    private suspend fun resolveMissing(sync: Sync) {
        val attempted = mutableSetOf<Long>()
        fun missing(id: Long) = id !in attempted && id !in state.value.confirmed
        while (state.value.sync === sync) {
            viewers.first { it.values.any(::missing) }
            delay(VISIBILITY_DELAY_MILLIS)
            for (id in viewers.value.values.toSet()) {
                if (state.value.sync !== sync) return
                if (!missing(id) || id !in viewers.value.values) continue
                attempted.add(id)
                val chat = try {
                    fetch(id)
                } catch (_: ApiException) {
                    continue
                }
                val row = marker(chat.id, chat.liveStreamUpdateTime) ?: continue
                if (row.first == id) confirm(sync, mapOf(row))
            }
        }
    }

    private fun confirm(sync: Sync, rows: Map<Long, Long>, loginIds: Set<Long> = emptySet()) {
        state.update {
            if (it.sync !== sync) it
            else it.copy(
                markers = it.markers + rows.filterKeys { id -> id !in it.confirmed },
                confirmed = it.confirmed + rows.keys + loginIds,
            )
        }
    }

    private fun markers(page: ChatPage) =
        page.items.mapNotNull { marker(it.id, it.liveStreamUpdateTime) }.toMap()

    private fun marker(id: String, time: String?): Pair<Long, Long>? {
        val chatId = id.toLongOrNull()?.takeUnless { it == 0L } ?: return null
        val value = time?.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        return chatId to value
    }

    private companion object {
        const val VISIBILITY_DELAY_MILLIS = 500L
    }
}
