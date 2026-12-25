package pw.komet.app.frontend.chats.chat

import kotlinx.coroutines.CancellationException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire

/**
 * CHAT_HISTORY through the SDK: backward from a time, or a window on both sides of it. Null when
 * the page could not be read, as with the server's own history.
 */
class SdkHistorySource(private val sdk: SdkCalls) : HistorySource {
    override suspend fun page(chatId: Long, from: Long, backward: Int, forward: Int): List<ContentMessagePayload>? = try {
        val items = if (forward > 0) {
            sdk.run { messagesHistoryWindow(chatId, from, backward.coerceIn(1, MAX_SIDE), forward.coerceIn(1, MAX_SIDE)) }.items
        } else {
            sdk.run { messagesHistory(chatId, from, backward.coerceIn(1, MAX_PAGE)) }.items
        }
        items.mapNotNull { runCatching { SdkWire.decode(it.rawMsgpackHex, ContentMessagePayload.serializer()) }.getOrNull() }
            .distinctBy { it.resolvedId }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val MAX_PAGE = 100
        const val MAX_SIDE = 99
    }
}
