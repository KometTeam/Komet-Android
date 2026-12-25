package pw.komet.app.frontend.chats.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForwardRequestTest {
    private fun message(id: String, time: Long) = ChatMessage(
        id = id,
        senderId = 1L,
        text = id,
        time = time,
        status = null,
        attachPreview = null,
        control = null,
        reply = null,
        forwarded = null,
    )

    /** They arrive in the target chat in the order they were written. */
    @Test
    fun messagesAreForwardedOldestFirst() {
        val request = forwardRequestOf(
            sourceChatId = 5L,
            messages = listOf(message("30", 300), message("10", 100), message("20", 200)),
            preview = "hi",
        )

        assertEquals(listOf(10L, 20L, 30L), request?.messageIds)
        assertEquals(5L, request?.sourceChatId)
    }

    /** A message still in the outbox has no server id to point at. */
    @Test
    fun aMessageTheServerHasNotSeenCannotBeForwarded() {
        val request = forwardRequestOf(
            sourceChatId = 5L,
            messages = listOf(message("${ChatController.PENDING_PREFIX}-17", 100)),
            preview = "",
        )

        assertNull(request)
    }

    @Test
    fun pendingMessagesAreDroppedFromAMixedSelection() {
        val request = forwardRequestOf(
            sourceChatId = 5L,
            messages = listOf(
                message("${ChatController.PENDING_PREFIX}-17", 50),
                message("42", 100),
            ),
            preview = "",
        )

        assertEquals(listOf(42L), request?.messageIds)
    }

    @Test
    fun nothingSelectedIsNothingToForward() {
        assertNull(forwardRequestOf(sourceChatId = 5L, messages = emptyList(), preview = ""))
    }
}
