package pw.komet.app.data.chats

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import pw.komet.app.core.database.DraftEntity
import pw.komet.app.core.database.KometDatabase

class DraftRepository(
    private val scope: CoroutineScope,
    private val accountId: Long,
    database: KometDatabase,
) {
    private val dao = database.drafts()

    val drafts: StateFlow<Map<Long, String>> = dao.observeAll(accountId)
        .map { rows -> rows.associate { it.chatId to it.text } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val pendingWrites = HashMap<Long, Job>()

    suspend fun draft(chatId: Long): String? = dao.draft(accountId, chatId)?.text

    /**
     * Debounced: the composer calls this on every keystroke. The write runs on the account
     * scope, so it still lands after the chat screen is gone.
     */
    fun save(chatId: Long, text: String) {
        synchronized(pendingWrites) {
            pendingWrites.remove(chatId)?.cancel()
            pendingWrites[chatId] = scope.launch {
                delay(WRITE_DELAY_MILLIS)
                write(chatId, text)
            }
        }
    }

    fun clear(chatId: Long) {
        synchronized(pendingWrites) { pendingWrites.remove(chatId)?.cancel() }
        scope.launch { dao.delete(accountId, chatId) }
    }

    private suspend fun write(chatId: Long, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            dao.delete(accountId, chatId)
        } else {
            dao.upsert(DraftEntity(accountId, chatId, trimmed, System.currentTimeMillis()))
        }
    }

    private companion object {
        const val WRITE_DELAY_MILLIS = 400L
    }
}
