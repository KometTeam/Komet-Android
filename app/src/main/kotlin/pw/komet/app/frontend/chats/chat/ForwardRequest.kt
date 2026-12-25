package pw.komet.app.frontend.chats.chat

/** What the composer of the target chat holds until the reader presses send. */
data class ForwardRequest(
    val sourceChatId: Long,
    val messageIds: List<Long>,
    val preview: String,
)

/** Only messages the server knows can be forwarded; a pending send has no id yet. */
fun forwardRequestOf(sourceChatId: Long, messages: List<ChatMessage>, preview: String): ForwardRequest? {
    val ids = messages.sortedBy { it.time }.mapNotNull { it.id.toLongOrNull() }
    return if (ids.isEmpty()) null else ForwardRequest(sourceChatId, ids, preview)
}
