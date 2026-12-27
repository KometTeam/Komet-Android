package pw.komet.app.data.calls

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pw.komet.app.data.contacts.ContactRepository

class CallRepository internal constructor(
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val resolvePeers: suspend (Set<Long>) -> Unit,
    private val source: CallSource,
) {
    constructor(scope: CoroutineScope, accountId: Long, contacts: ContactRepository, source: CallSource) :
        this(scope, accountId, contacts::resolve, source)

    private val _calls = MutableStateFlow<List<CallEntry>>(emptyList())
    val calls: StateFlow<List<CallEntry>> = _calls.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val lock = Any()
    private var confirmed = emptyList<CallEntry>()
    private val deleting = mutableSetOf<String>()
    private var clearing = false
    private var generation = 0L
    private var reloadPending = false

    fun load() {
        val request = synchronized(lock) {
            if (clearing || deleting.isNotEmpty()) {
                reloadPending = true
                return
            }
            ++generation
        }
        scope.launch {
            val entries = try {
                source.history(accountId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            resolvePeers(entries.mapNotNullTo(HashSet()) { it.peerId.takeIf { id -> id != 0L } })
            synchronized(lock) {
                if (request != generation) return@launch
                confirmed = entries
                _calls.value = entries
                _loaded.value = true
            }
        }
    }

    suspend fun delete(entry: CallEntry): Boolean {
        if (entry.historyIds.isEmpty()) return false
        val ids = entry.historyIds.map { id -> id.toLongOrNull()?.takeUnless { it == 0L } ?: return false }
        return remove(entry) { source.deleteHistory(ids) }
    }

    suspend fun clearHistory(): Boolean = remove(null) { source.clearHistory() }

    private suspend fun remove(entry: CallEntry?, send: suspend () -> Boolean): Boolean {
        synchronized(lock) {
            if (clearing || (entry != null && entry !in _calls.value)) return false
            generation++
            if (entry == null) clearing = true else deleting += entry.id
            publish()
        }
        var accepted = false
        try {
            accepted = send()
            return accepted
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            return false
        } catch (_: Exception) {
            return false
        } finally {
            val reload = synchronized(lock) {
                if (entry == null) {
                    clearing = false
                    if (accepted) confirmed = emptyList()
                } else {
                    deleting -= entry.id
                    if (accepted) confirmed = confirmed.filterNot { it.id == entry.id }
                }
                publish()
                val ready = reloadPending && !clearing && deleting.isEmpty()
                if (ready) reloadPending = false
                ready
            }
            if (reload) load()
        }
    }

    private fun publish() {
        _calls.value = if (clearing) emptyList() else confirmed.filterNot { it.id in deleting }
    }
}
