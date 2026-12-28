package pw.komet.app.frontend.chats

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import pw.komet.app.core.database.DraftEntity
import pw.komet.app.core.database.OutboxEntity
import pw.komet.app.data.chats.AttachmentPreview
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.data.chats.MessagePreview
import pw.komet.app.data.chats.OwnStatus
import pw.komet.app.data.crypto.Decryption
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.media.PendingAttachmentKind
import pw.komet.app.data.media.encodeAttachments

class ChatListRowsTest {
    private val saved = ChatPreview(
        id = 0L,
        title = null,
        isSavedMessages = true,
        lastMessageTime = 10L,
        preview = MessagePreview.Attachment(AttachmentPreview.Poll, "Old"),
    )
    private val peer = ChatPreview(1L, "Peer", lastMessageTime = 80L)
    private val video = PendingAttachment(PendingAttachmentKind.VIDEO, "file:///video", "clip.mp4")

    private fun send(
        id: Long = saved.id,
        time: Long = 100L,
        text: String = "",
        attachment: PendingAttachment? = null,
    ) = OutboxEntity(7L, -time, id, text, time, 0, false, null, null, encodeAttachments(listOfNotNull(attachment)))

    private fun fold(
        rows: List<ChatPreview>,
        entry: OutboxEntity?,
        draft: DraftEntity? = null,
        encrypted: Set<Long> = emptySet(),
    ) = foldChatList(
        rows,
        entry?.let { mapOf(it.chatId to it) }.orEmpty(),
        draft?.let { mapOf(it.chatId to it) }.orEmpty(),
        encrypted,
    )

    @Test
    fun aVideoInSavedMessagesMovesAboveUnpinnedRowsAndKeepsThePinnedOrder() {
        val pins = listOf(peer.copy(id = 3, isPinned = true), peer.copy(id = 4, isPinned = true, lastEventTime = 200))
        val event = peer.copy(id = 2L, lastMessageTime = 20L, lastEventTime = 90L)
        val rows = pins + listOf(event, peer, saved)
        val result = fold(rows, send(attachment = video))
        assertEquals(pins + listOf(event, peer), result.filter { it.id != 0L })
        assertEquals(2, result.indexOfFirst { it.id == 0L })
        assertEquals(100L, result[2].lastMessageTime)
        assertEquals(MessagePreview.Attachment(AttachmentPreview.Video), result[2].preview)
        assertEquals(OwnStatus.SENDING, result[2].ownStatus)
        assertEquals(rows.map { it.id }, fold(rows, send(id = 4L, time = 300L, text = "pin")).map { it.id })
    }

    @Test
    fun newerOrEqualServerMessagesWinAndANewerFailureChangesOnlyTheOutgoingFields() {
        val group = peer.copy(senderName = "Other", unreadCount = 8, markedAsUnread = true, isMuted = true)
        for (time in listOf(79L, 80L)) {
            assertSame(group, fold(listOf(group), send(group.id, time, "old")).single())
        }
        val failed = send(group.id, text = "latest").copy(failed = true)
        assertEquals(
            group.copy(
                preview = MessagePreview.Text("latest"), senderName = null, lastMessageTime = 100L,
                lastEventTime = 100L, ownStatus = OwnStatus.ERROR,
            ),
            fold(listOf(group), failed).single(),
        )
    }

    @Test
    fun aDraftMustBeNewerThanBothTheLastMessageAndTheLocalSend() {
        val draft = DraftEntity(7L, peer.id, "draft", 90L)
        val pending = send(peer.id, text = "message")
        val chats = listOf(peer)
        assertEquals("draft", fold(chats, null, draft).single().draft)
        assertNull(fold(chats, pending, draft).single().draft)
        assertNull(fold(chats, pending, draft.copy(updatedAt = 100L)).single().draft)
        assertEquals("draft", fold(chats, pending, draft.copy(updatedAt = 101L)).single().draft)
        assertNull(fold(chats, null, draft.copy(updatedAt = 70L)).single().draft)
    }

    @Test
    fun captionsKeepTheMediaKindAndFileNamesAndPollQuestionsAreDetails() {
        fun preview(kind: PendingAttachmentKind, text: String = "") = fold(
            listOf(saved), send(text = text, attachment = video.copy(kind = kind, name = "name")),
        ).single().preview
        assertEquals(MessagePreview.Attachment(AttachmentPreview.Photo, caption = "trip"), preview(PendingAttachmentKind.PHOTO, "trip"))
        assertEquals(MessagePreview.Attachment(AttachmentPreview.Video, caption = "trip"), preview(PendingAttachmentKind.VIDEO, "trip"))
        assertEquals(MessagePreview.Attachment(AttachmentPreview.File, caption = "trip"), preview(PendingAttachmentKind.FILE, "trip"))
        assertEquals(MessagePreview.Attachment(AttachmentPreview.File, "name"), preview(PendingAttachmentKind.FILE))
        assertEquals(MessagePreview.Attachment(AttachmentPreview.Sticker), preview(PendingAttachmentKind.STICKER))
        assertEquals(MessagePreview.Attachment(AttachmentPreview.Poll, "name"), preview(PendingAttachmentKind.POLL))
        assertEquals(MessagePreview.Attachment(AttachmentPreview.Voice), preview(PendingAttachmentKind.VOICE))
        assertEquals(MessagePreview.Attachment(AttachmentPreview.VideoNote), preview(PendingAttachmentKind.VIDEO_NOTE))
        assertEquals(MessagePreview.Text("reply"), preview(PendingAttachmentKind.STORY_REPLY, "reply"))
    }

    @Test
    fun encryptedWireTextAndFileTicketsAreReadBeforeRendering() = runTest {
        val encrypted = setOf(peer.id)
        fun preview(file: String? = null): MessagePreview {
            val attachment = file?.let { video.copy(kind = PendingAttachmentKind.FILE, name = it) }
            val pending = send(peer.id, text = "wire", attachment = attachment)
            return fold(listOf(peer), pending, encrypted = encrypted).single().preview
        }
        assertEquals(MessagePreview.Text("mine"), preview().readable {
            assertEquals("wire", it)
            Decryption.Text("mine")
        })
        assertEquals(MessagePreview.Unreadable, preview().readable { Decryption.WrongKey })
        assertEquals(MessagePreview.Attachment(AttachmentPreview.Photo), preview("photo.kce").readable {
            Decryption.Ticket(byteArrayOf())
        })
        assertEquals(MessagePreview.Unreadable, preview("photo.kce").readable { Decryption.WrongKey })
    }

    @Test
    fun onlyTheArchivedRowChangesAndCancellationRestoresItsOriginalPosition() {
        val sending = send(peer.id, time = 120L, text = "waiting")
        val archive = listOf(peer.copy(id = 8L, lastEventTime = 110L), peer)
        val before = ChatListRows(listOf(saved), archive, mapOf(peer.id to sending))
        assertEquals(listOf(saved), fold(before.main, sending))
        assertEquals(peer.id, fold(archive, sending).first().id)
        val cancelled = before.copy(pending = emptyMap()).handoff(before) { null }
        assertEquals(archive, foldChatList(archive, cancelled.pending, emptyMap(), emptySet()))
    }

    @Test
    fun deletingTheOutboxRowBeforeTheChatRefreshNeverRestoresTheOldPreview() {
        val pending = send(attachment = video)
        val uploading = ChatListRows(listOf(peer, saved), pending = mapOf(saved.id to pending))
        val removed = uploading.copy(pending = emptyMap())
        fun ChatListRows.visible() = foldChatList(main, this.pending, emptyMap(), emptySet())
        val waiting = removed.handoff(uploading) { if (it == pending.cid) 99L else null }
        assertEquals(uploading.visible(), waiting.visible())
        val sent = saved.copy(lastMessageTime = 99L, lastEventTime = 99L, preview = MessagePreview.Attachment(AttachmentPreview.Video))
        val confirmed = removed.copy(main = listOf(sent, peer)).handoff(waiting) { 99L }
        assertEquals(listOf(sent, peer), confirmed.visible())
        assertEquals(emptyMap<Long, OutboxEntity>(), confirmed.pending)
        val next = send(time = 101L, text = "next")
        assertEquals(MessagePreview.Text("next"), removed.copy(pending = mapOf(saved.id to next)).handoff(waiting) { 99L }.visible().first().preview)
    }
}
