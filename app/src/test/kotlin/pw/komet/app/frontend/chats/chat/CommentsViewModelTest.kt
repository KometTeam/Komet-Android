package pw.komet.app.frontend.chats.chat

import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.data.chats.CommentRepository
import pw.komet.app.data.chats.CommentSource
import pw.komet.app.data.chats.CommentThread
import pw.komet.app.data.media.CommentMedia

@OptIn(ExperimentalCoroutinesApi::class)
class CommentsViewModelTest {
    private val thread = CommentThread(-7L, 123L)

    @Test
    fun mediaAndStickersRespectTheAuthorAndOnlyExplicitFailedMediaRetriesReuseTheId() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val source = FakeComments()
        val repository = CommentRepository(backgroundScope, source, MutableStateFlow(false), MutableSharedFlow())
        val model = CommentsViewModel(thread, 1, repository, {}, dispatcher)
        try {
            val pick = CommentMedia("content://gallery/1", CommentMedia.Kind.Photo, "1.jpg")
            val album = listOf(pick, CommentMedia("content://gallery/2", CommentMedia.Kind.Video, "2.mp4"))
            model.writeAs(false)
            source.sendFailure = ApiException(ApiError.NotConnected)
            model.sendGallery(album, " caption ", ownsChannel = true)
            model.submit(true)
            model.sendSticker(8L, true)
            assertTrue(model.saving)
            runCurrent()
            assertEquals(album, model.media)
            assertEquals(listOf(album), source.albums)
            assertEquals(CommentNotice.Failure(ApiError.NotConnected), model.notices.first())
            source.sendFailure = null
            model.submit(true)
            runCurrent()
            assertEquals(2, source.uploads.size)
            assertEquals(listOf(album, album), source.albums)
            assertEquals(source.uploads.first(), source.uploads.last())
            assertEquals(false, source.uploads.last().second)
            assertEquals("caption", model.messages.single().text)
            assertEquals("https://example.test/1.jpg", model.messages.single().media.single().url)
            assertNull(model.media)
            assertTrue(model.composer.text.isEmpty())
            model.writeAs(true)
            model.change(TextFieldValue("draft"))
            model.sendSticker(8L, true)
            model.sendSticker(8L, true)
            runCurrent()
            assertEquals(listOf(8L to true), source.stickers)
            assertEquals("8", model.messages.last().sticker?.stickerId)
            assertEquals("draft", model.composer.text)
            model.attachDocument(CommentMedia("content://documents/a", CommentMedia.Kind.File, "a.txt"))
            source.sendFailure = ApiException(ApiError.Timeout, unknownDelivery = true)
            model.submit(true)
            runCurrent()
            assertEquals(CommentNotice.UnknownDelivery, model.notices.first())
            model.submit(true)
            runCurrent()
            assertNull(model.media)
            assertEquals(3, source.uploads.size)
            assertEquals(true, source.uploads.last().second)
            assertTrue(source.sends.isEmpty())
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun moderationOnlyRemovesThatAuthorsVisibleCommentsAfterOneAdminAcknowledgement() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val source = FakeComments()
        val pushes = MutableSharedFlow<ServerPush>()
        val repository = CommentRepository(backgroundScope, source, MutableStateFlow(true), pushes)
        val model = CommentsViewModel(thread, 1, repository, {}, dispatcher)
        try {
            model.start()
            runCurrent()
            pushes.emit(ServerPush.Comment(-7, 123, row(54).copy(sender = JsonPrimitive(3))))
            pushes.emit(ServerPush.Comment(-7, 123, row(55).copy(sender = JsonPrimitive(1))))
            pushes.emit(ServerPush.Comment(-7, 123, row(56).copy(type = "CHANNEL")))
            runCurrent()
            val target = model.messages.first()
            model.deleteByUser(target, false)
            model.deleteByUser(model.messages.first { it.id == "55" }, true)
            model.deleteByUser(model.messages.last(), true)
            runCurrent()
            assertTrue(source.moderations.isEmpty())
            model.replyTo(target)
            source.moderationFailed = true
            model.deleteByUser(target, true)
            model.deleteByUser(target, true)
            runCurrent()
            assertEquals(1, source.moderations.size)
            assertEquals(53, model.messages.size)
            assertEquals(CommentNotice.Failure(ApiError.Timeout), model.notices.first())
            source.moderationFailed = false
            model.deleteByUser(target, true)
            runCurrent()
            assertEquals(CommentNotice.DeletedByUser, model.notices.first())
            assertEquals(2L to 1L, source.moderations.last())
            assertNull(model.reply)
            pushes.emit(ServerPush.Comment(-7, 123, row(1)))
            pushes.emit(ServerPush.Comment(-7, 123, row(57)))
            runCurrent()
            assertEquals(listOf("54", "55", "56", "57"), model.messages.map { it.id })
        } finally {
            model.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun historyPagesOverlapLiveEventsStayInTheirThreadAndReconnectSubscribesAgain() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val source = FakeComments()
        val online = MutableStateFlow(false)
        val pushes = MutableSharedFlow<ServerPush>()
        val repository = CommentRepository(backgroundScope, source, online, pushes)
        val model = CommentsViewModel(thread, 1, repository, {}, dispatcher)
        try {
            model.start()
            model.start()
            runCurrent()
            assertTrue(source.subscriptions.isEmpty())
            online.value = true
            runCurrent()
            assertEquals(listOf(true), source.subscriptions)
            assertEquals(50, model.messages.size)
            assertEquals(CommentPage.More, model.page)
            model.more()
            model.more()
            runCurrent()
            assertEquals(2, source.pages.size)
            assertEquals(listOf(0L, 50_000L), source.pages)
            assertEquals(51, model.messages.size)
            assertEquals(CommentPage.End, model.page)
            pushes.emit(ServerPush.Comment(-7, 124, row(52)))
            pushes.emit(ServerPush.Comment(-8, 123, row(53)))
            pushes.emit(ServerPush.Message(-7, row(54)))
            pushes.emit(ServerPush.Comment(-7, 123, row(55)))
            runCurrent()
            assertEquals(52, model.messages.size)
            assertEquals("55", model.messages.last().id)
            online.value = false
            runCurrent()
            online.value = true
            runCurrent()
            assertEquals(listOf(true, true), source.subscriptions)
            assertEquals(3, source.pages.size)
            assertEquals(52, model.messages.size)
            pushes.emit(ServerPush.CommentsDeleted(-7, 124, setOf("51")))
            pushes.emit(ServerPush.CommentsDeleted(-7, 123, setOf("55")))
            runCurrent()
            assertEquals("51", model.messages.last().id)
            assertEquals(51, model.messages.size)
            model.viewModelScope.cancel()
            runCurrent()
            assertEquals(listOf(true, true, false), source.subscriptions)
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun aFailedReplyRetriesWithTheSameIdAndEditingPreservesADraft() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val source = FakeComments()
        val repository = CommentRepository(backgroundScope, source, MutableStateFlow(true), MutableSharedFlow())
        val model = CommentsViewModel(thread, 1, repository, {}, dispatcher)
        try {
            model.start()
            runCurrent()
            model.more()
            runCurrent()
            model.replyTo(model.messages.last())
            model.change(TextFieldValue(" reply "))
            model.submit()
            assertTrue(model.messages.last().sending)
            assertEquals("51", model.messages.last().reply?.messageId)
            assertTrue(model.composer.text.isEmpty())
            runCurrent()
            val failed = model.messages.last()
            assertTrue(failed.failed)
            model.retry(failed.id)
            model.retry(failed.id)
            runCurrent()
            assertEquals(2, source.sends.size)
            assertEquals(source.sends.first(), source.sends.last())
            assertEquals(51L, source.sends.last().second)
            val sent = model.messages.last()
            assertEquals("reply", sent.text)
            assertEquals("52", sent.id)
            assertFalse(sent.sending)
            model.change(TextFieldValue("draft"))
            model.edit(sent)
            model.change(TextFieldValue("edited"))
            model.submit()
            runCurrent()
            assertEquals("draft", model.composer.text)
            assertEquals("edited", model.messages.last().text)
            model.delete(sent)
            runCurrent()
            assertEquals("51", model.messages.last().id)
        } finally {
            model.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private inner class FakeComments : CommentSource {
        val pages = mutableListOf<Long>()
        val subscriptions = mutableListOf<Boolean>()
        val sends = mutableListOf<Pair<Long, Long?>>()
        val uploads = mutableListOf<Pair<Long, Boolean?>>()
        val albums = mutableListOf<List<CommentMedia>>()
        val stickers = mutableListOf<Pair<Long, Boolean?>>()
        val moderations = mutableListOf<Pair<Long, Long>>()
        var moderationFailed = false
        var sendFailure: ApiException? = null

        override suspend fun subscribe(thread: CommentThread, enabled: Boolean) {
            assertEquals(this@CommentsViewModelTest.thread, thread)
            subscriptions += enabled
        }

        override suspend fun history(thread: CommentThread, from: Long, forward: Int): List<ContentMessagePayload> {
            assertEquals(50, forward)
            pages += from
            return (1..51).map(::row).filter { it.resolvedTime >= from }.take(forward)
        }

        override suspend fun send(thread: CommentThread, cid: Long, text: String, replyTo: Long?, asChannel: Boolean?): ContentMessagePayload {
            sends += cid to replyTo
            if (sends.size == 1) throw ApiException(ApiError.NotConnected)
            return row(52).copy(sender = JsonPrimitive(1), text = text)
        }

        override suspend fun edit(thread: CommentThread, id: Long, text: String) =
            row(id.toInt()).copy(sender = JsonPrimitive(1), text = text, status = "EDITED")

        override suspend fun sendMedia(
            thread: CommentThread, cid: Long, media: List<CommentMedia>, caption: String, asChannel: Boolean?,
        ): ContentMessagePayload {
            assertEquals(this@CommentsViewModelTest.thread, thread)
            uploads += cid to asChannel
            albums += media
            sendFailure?.let { throw it }
            return row(52).copy(
                sender = JsonPrimitive(1), text = caption,
                attaches = listOf(ContentAttachmentPayload(type = "PHOTO", baseUrl = "https://example.test/1.jpg")),
            )
        }

        override suspend fun sendSticker(
            thread: CommentThread, cid: Long, stickerId: Long, asChannel: Boolean?,
        ): ContentMessagePayload {
            stickers += stickerId to asChannel
            return row(53).copy(
                sender = JsonPrimitive(1), text = "",
                attaches = listOf(ContentAttachmentPayload(type = "STICKER", stickerId = JsonPrimitive(stickerId), url = "https://example.test/8")),
            )
        }

        override suspend fun deleteByUser(thread: CommentThread, userId: Long, messageId: Long) {
            assertEquals(this@CommentsViewModelTest.thread, thread)
            moderations += userId to messageId
            if (moderationFailed) throw ApiException(ApiError.Timeout, unknownDelivery = true)
        }

        override suspend fun delete(thread: CommentThread, id: Long) = id == 52L
        override suspend fun react(thread: CommentThread, id: Long, emoji: String?) = ReactionInfoPayload(yourReaction = emoji)
        override suspend fun counts(chatId: Long, postIds: List<Long>) = emptyMap<Long, Int>()
    }

    private fun row(id: Int) = ContentMessagePayload(
        id = JsonPrimitive(id),
        time = JsonPrimitive(id * 1000),
        sender = JsonPrimitive(2),
        text = "comment $id",
    )
}
