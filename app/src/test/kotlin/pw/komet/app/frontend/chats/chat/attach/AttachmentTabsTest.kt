package pw.komet.app.frontend.chats.chat.attach

import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentTabsTest {
    @Test
    fun aCommentHasOnlyGalleryAndFileWhileChatsKeepAllFiveTabs() {
        val comment = AttachmentActions(onPickFile = {})
        assertEquals(listOf(AttachmentTab.Gallery, AttachmentTab.File), comment.tabs)
        val chat = AttachmentActions(onPickFile = {}, onShareLocation = {}, onCreatePoll = {}, onSendContact = {})
        assertEquals(AttachmentTab.entries, chat.tabs)
    }
}
