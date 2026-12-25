package pw.komet.app.data.chats

import pw.komet.app.backend.sdk.SdkCalls

/** Tells the server a chat is read up to a message; failures are thrown as `ApiException`. */
fun interface ReadMarkSource {
    suspend fun markRead(chatId: Long, messageId: Long, time: Long)
}

class SdkReadMarks(private val sdk: SdkCalls) : ReadMarkSource {
    override suspend fun markRead(chatId: Long, messageId: Long, time: Long) {
        sdk.run { messagesMarkRead(chatId, messageId, time) }
    }
}
