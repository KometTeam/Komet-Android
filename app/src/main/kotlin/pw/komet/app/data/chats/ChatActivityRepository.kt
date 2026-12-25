package pw.komet.app.data.chats

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pw.komet.app.backend.Api
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.protocol.TypingRequest

enum class ChatActivityKind { Typing, Sticker }

/** Plain typing sends no name at all; see [TypingRequest]. */
private fun ChatActivityKind.wireType(): String? = when (this) {
    ChatActivityKind.Typing -> null
    ChatActivityKind.Sticker -> "STICKER"
}

/** Who is currently typing (or picking a sticker) in a chat. */
data class ChatActivity(val kind: ChatActivityKind, val userIds: List<Long>)

/**
 * The server sends a typing notice per keystroke burst with no matching "stopped" event,
 * so each entry carries its own deadline and is dropped when it lapses. The sender side
 * repeats while the user keeps typing, at a shorter interval than that deadline.
 */
class ChatActivityRepository(
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val send: ActivitySender,
) {
    private class Entry(val kind: ChatActivityKind, val expiresAt: Long)

    private val entries = HashMap<Long, MutableMap<Long, Entry>>()
    private var sweeper: Job? = null

    private val _activities = MutableStateFlow<Map<Long, ChatActivity>>(emptyMap())
    val activities: StateFlow<Map<Long, ChatActivity>> = _activities.asStateFlow()

    fun observePushes() {
        scope.launch {
            Api.pushes.collect(::accept)
        }
    }

    internal fun accept(push: ServerPush) {
        if (push is ServerPush.Typing) onTyping(push)
    }

    fun activityIn(chatId: Long): ChatActivity? = _activities.value[chatId]

    /** Repeated while the activity continues, well inside the deadline the peer applies. */
    fun notifyActivity(chatId: Long, kind: ChatActivityKind = ChatActivityKind.Typing) {
        scope.launch {
            runCatching { send(chatId, kind) }
        }
    }

    fun clear(chatId: Long, userId: Long) {
        synchronized(entries) {
            entries[chatId]?.remove(userId)
            if (entries[chatId]?.isEmpty() == true) entries.remove(chatId)
        }
        publish()
    }

    private fun onTyping(push: ServerPush.Typing) {
        if (push.userId == accountId || push.userId == 0L) return
        val kind = if (push.type.equals("STICKER", ignoreCase = true)) {
            ChatActivityKind.Sticker
        } else {
            ChatActivityKind.Typing
        }
        synchronized(entries) {
            entries.getOrPut(push.chatId) { HashMap() }[push.userId] =
                Entry(kind, System.currentTimeMillis() + TTL_MILLIS)
        }
        publish()
        startSweeper()
    }

    /**
     * One sweeper while anything can expire. Starting it and its giving up are decided under the
     * same lock: a "typing" that arrived just as the last one expired found the sweeper still
     * running, did not start another, and then stayed on screen for good.
     */
    private fun startSweeper() {
        synchronized(entries) {
            if (sweeper != null) return
            sweeper = scope.launch {
                while (isActive) {
                    delay(SWEEP_MILLIS)
                    if (!prune()) break
                }
            }
        }
    }

    /** False once nothing is left to expire, so the sweeper can stop. */
    private fun prune(): Boolean {
        val now = System.currentTimeMillis()
        val remaining = synchronized(entries) {
            entries.values.forEach { users -> users.values.removeAll { it.expiresAt <= now } }
            entries.entries.removeAll { it.value.isEmpty() }
            entries.isNotEmpty().also { if (!it) sweeper = null }
        }
        publish()
        return remaining
    }

    private fun publish() {
        _activities.value = synchronized(entries) {
            entries.mapValues { (_, users) ->
                ChatActivity(
                    kind = users.values.firstOrNull()?.kind ?: ChatActivityKind.Typing,
                    userIds = users.keys.toList(),
                )
            }
        }
    }

    private companion object {
        const val TTL_MILLIS = 6_000L
        const val SWEEP_MILLIS = 1_000L
    }
}

/** Telling the chat that one is typing or picking a sticker; failures are thrown and dropped by the caller. */
fun interface ActivitySender {
    suspend operator fun invoke(chatId: Long, kind: ChatActivityKind)
}

/** The same through the SDK's `chatsSendActivity`. */
class SdkActivitySender(private val sdk: pw.komet.app.backend.sdk.SdkCalls) : ActivitySender {
    override suspend fun invoke(chatId: Long, kind: ChatActivityKind) {
        val activity = when (kind) {
            ChatActivityKind.Typing -> kolibri.sdk.Ksdk.ACTIVITY_TYPING
            ChatActivityKind.Sticker -> kolibri.sdk.Ksdk.ACTIVITY_STICKER
        }
        sdk.run { chatsSendActivity(chatId, activity) }
    }
}
