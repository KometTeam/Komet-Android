package pw.komet.app.data.calls

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pw.komet.app.data.contacts.ContactRepository

class CallRepository(
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val contacts: ContactRepository,
    private val source: CallSource,
) {
    private val _calls = MutableStateFlow<List<CallEntry>>(emptyList())
    val calls: StateFlow<List<CallEntry>> = _calls.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    fun load() {
        scope.launch {
            val entries = runCatching { source.history(accountId) }.getOrNull() ?: return@launch
            contacts.resolve(entries.mapNotNullTo(HashSet()) { it.peerId.takeIf { id -> id != 0L } })
            _calls.value = entries
            _loaded.value = true
        }
    }
}
