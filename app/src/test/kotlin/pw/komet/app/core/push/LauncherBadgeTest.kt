package pw.komet.app.core.push

import org.junit.Assert.assertEquals
import org.junit.Test
import pw.komet.app.data.chats.ChatPreview

class LauncherBadgeTest {
    private val chats = listOf(
        ChatPreview(id = 1, title = "a", unreadCount = 3),
        ChatPreview(id = 2, title = "b", unreadCount = 5, isMuted = true),
        ChatPreview(id = 3, title = "c", unreadCount = 0),
        ChatPreview(id = 4, title = "d", unreadCount = 1),
    )

    @Test
    fun messagesOfUnmutedChatsAreCountedByDefault() {
        assertEquals(4, LauncherBadge.count(chats, enabled = true, includeMuted = false, countMessages = true))
    }

    @Test
    fun mutedChatsJoinOnlyWhenAsked() {
        assertEquals(9, LauncherBadge.count(chats, enabled = true, includeMuted = true, countMessages = true))
    }

    @Test
    fun chatsInsteadOfMessages() {
        assertEquals(2, LauncherBadge.count(chats, enabled = true, includeMuted = false, countMessages = false))
        assertEquals(3, LauncherBadge.count(chats, enabled = true, includeMuted = true, countMessages = false))
    }

    @Test
    fun offShowsNothing() {
        assertEquals(0, LauncherBadge.count(chats, enabled = false, includeMuted = true, countMessages = true))
    }
}
