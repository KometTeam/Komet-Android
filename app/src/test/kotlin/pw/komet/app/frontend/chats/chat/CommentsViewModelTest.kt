package pw.komet.app.frontend.chats.chat

import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.data.chats.CommentRepository
import pw.komet.app.data.chats.CommentSource
import pw.komet.app.data.chats.CommentThread

@OptIn(ExperimentalCoroutinesApi::class)
class CommentsViewModelTest {
    private val thread = CommentThread(-7L, 123L)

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
