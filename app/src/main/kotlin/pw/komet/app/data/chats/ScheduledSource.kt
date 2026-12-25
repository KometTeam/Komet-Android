package pw.komet.app.data.chats

import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkDraft
import pw.komet.app.backend.sdk.SdkWire

/** The server-held queue of a chat's scheduled messages; failures are thrown as `ApiException`. */
interface ScheduledSource {
    suspend fun list(chatId: Long): List<ContentMessagePayload>

    suspend fun schedule(chatId: Long, cid: Long, text: String, timeToFire: Long, elements: List<MessageElementPayload>)

    /** Moves a message to [timeToFire]; its [text] is the one it already has. */
    suspend fun reschedule(chatId: Long, messageId: Long, text: String, timeToFire: Long)

    suspend fun cancel(chatId: Long, messageId: Long)
}

/**
 * The SDK's queue. It wants a positive client id (the app's are negative milliseconds), and
 * moving keeps the text and its styles as they are, where MSG_EDIT with the text alone drops them.
 */
class SdkScheduledSource(private val sdk: SdkCalls) : ScheduledSource {
    override suspend fun list(chatId: Long): List<ContentMessagePayload> =
        sdk.run { messagesScheduled(chatId) }.items.mapNotNull { item ->
            runCatching { SdkWire.decode(item.message.rawMsgpackHex, ContentMessagePayload.serializer()) }.getOrNull()
        }

    override suspend fun schedule(chatId: Long, cid: Long, text: String, timeToFire: Long, elements: List<MessageElementPayload>) {
        val data = SdkDraft.formattedJson(text, elements)
        sdk.run { messagesScheduleFormatted(chatId, kotlin.math.abs(cid), data, timeToFire, 1) }
    }

    override suspend fun reschedule(chatId: Long, messageId: Long, text: String, timeToFire: Long) {
        sdk.run { messagesReschedule(chatId, messageId, timeToFire) }
    }

    override suspend fun cancel(chatId: Long, messageId: Long) {
        sdk.run { messagesCancelScheduled(chatId, messageId) }
    }
}
