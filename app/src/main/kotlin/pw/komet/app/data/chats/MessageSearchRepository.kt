package pw.komet.app.data.chats

import kotlinx.coroutines.CancellationException
import pw.komet.app.backend.protocol.ChatMessageSearchResponse
import pw.komet.app.backend.sdk.SdkCalls
import pw.komet.app.backend.sdk.SdkWire

/** One page of in-chat search after [marker] (null for the first); failures are thrown. */
fun interface MessageSearchSource {
    suspend fun page(chatId: Long, query: String, marker: String?, count: Int): MessageSearchAnswer
}

/** The server's answer and where the next page starts, which the SDK keeps opaque. */
class MessageSearchAnswer(val response: ChatMessageSearchResponse, val next: String?)

/**
 * MSG_SEARCH (73). Results are not stored: they are a view, not a piece of history. The
 * answer names the `total` and a `marker` — how many hits have been handed out so far —
 * which the next page is asked from; a page past the last answers with no marker.
 * Checked against the live server: it ignores any sender filter (`senderId`, `userId`).
 */
class MessageSearchRepository(
    private val source: MessageSearchSource,
    private val touch: suspend (chatId: Long) -> Unit = {},
) {
    /** MAX's 72 as its search opens in a chat; nothing is shown of the answer, a failure is let go. */
    suspend fun opened(chatId: Long) {
        try {
            touch(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    suspend fun search(chatId: Long, query: String, marker: String? = null, count: Int = PAGE): MessageSearchPage {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return MessageSearchPage.EMPTY
        val answer = runCatching { source.page(chatId, trimmed, marker, count) }.getOrNull() ?: return MessageSearchPage.EMPTY
        val page = MessageSearchParser.page(answer.response)
        return page.copy(nextMarker = answer.next.takeIf { page.hits.isNotEmpty() })
    }

    private companion object {
        const val PAGE = 30
    }
}

/** The cursor keeps the first page's size and holds for one connection only. */
class SdkMessageSearch(private val sdk: SdkCalls) : MessageSearchSource {
    override suspend fun page(chatId: Long, query: String, marker: String?, count: Int): MessageSearchAnswer {
        val page = sdk.run { if (marker == null) messagesSearchPage(chatId, count.coerceIn(1, 100), query) else messagesSearchNext(marker, query) }
        val response = SdkWire.decode(page.rawMsgpackHex, ChatMessageSearchResponse.serializer())
        return MessageSearchAnswer(response, page.nextCursor)
    }
}
