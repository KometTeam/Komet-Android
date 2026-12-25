package pw.komet.app.data.chats

/**
 * What a NOTIF_CHAT (135) means for a chat already held, as MAX's own client decides it: the push
 * carries the whole chat, and a history cleared on another device arrives as nothing but the chat
 * with its `created` moved on — no last message, nothing new — to be cleared up to its
 * `lastEventTime`. A push about an older life of the chat (its `created` behind the stored one) is
 * stale, and `REMOVED` takes the chat away.
 */
sealed interface ChatPushEffect {
    data object Ignore : ChatPushEffect
    data object Remove : ChatPushEffect
    data class ClearHistory(val upTo: Long) : ChatPushEffect
    data object Store : ChatPushEffect

    companion object {
        fun of(
            storedCreated: Long?,
            created: Long?,
            status: String?,
            hasLastMessage: Boolean,
            newMessages: Long,
            lastEventTime: Long?,
        ): ChatPushEffect {
            if (storedCreated != null && created != null && created in 1 until storedCreated) return Ignore
            if (status == "REMOVED") return Remove
            val moved = storedCreated != null && created != null && created > storedCreated
            val active = status != "LEFT" && status != "CLOSED"
            if (moved && active && !hasLastMessage && newMessages == 0L && lastEventTime != null && lastEventTime > 0) {
                return ClearHistory(lastEventTime)
            }
            return Store
        }
    }
}
