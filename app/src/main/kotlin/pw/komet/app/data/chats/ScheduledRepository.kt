package pw.komet.app.data.chats

import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageElementPayload

/**
 * Messages the server holds until their time comes. They are NOT history and never enter
 * Room: the queue lives on the server, and a stale local copy would show a message that has
 * already been sent, or hide one the user moved from another device.
 */
class ScheduledRepository(private val source: ScheduledSource) {
    /** The DELAYED queue, oldest firing time first. */
    suspend fun list(chatId: Long): List<ContentMessagePayload> =
        runCatching { source.list(chatId) }.getOrDefault(emptyList())
            .sortedBy { it.resolvedTimeToFire ?: it.resolvedTime }

    suspend fun schedule(
        chatId: Long,
        text: String,
        timeToFire: Long,
        elements: List<MessageElementPayload>,
    ): Boolean = runCatching { source.schedule(chatId, -System.currentTimeMillis(), text, timeToFire, elements) }.isSuccess

    /** Moves the message; [text] is its own, the server's MSG_EDIT needs it again. */
    suspend fun reschedule(
        chatId: Long,
        messageId: String,
        text: String,
        timeToFire: Long,
    ): Boolean {
        val id = messageId.toLongOrNull() ?: return false
        return runCatching { source.reschedule(chatId, id, text, timeToFire) }.isSuccess
    }

    suspend fun cancel(chatId: Long, messageId: String): Boolean {
        val id = messageId.toLongOrNull() ?: return false
        return runCatching { source.cancel(chatId, id) }.isSuccess
    }
}
