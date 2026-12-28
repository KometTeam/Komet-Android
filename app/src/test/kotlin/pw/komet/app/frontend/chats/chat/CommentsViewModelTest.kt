package pw.komet.app.frontend.chats.chat

import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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
import pw.komet.app.data.chats.CommentTransfer
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.stickers.Sticker

@OptIn(ExperimentalCoroutinesApi::class)
class CommentsViewModelTest {
    private val thread = CommentThread(-7L, 123L)
    private val album = listOf(
        CommentMedia("content://gallery/1", CommentMedia.Kind.Photo, "1.jpg"),
        CommentMedia("file:///picks/2.mp4", CommentMedia.Kind.Video, "2.mp4"),
    )
    private val document = CommentMedia("content://documents/a", CommentMedia.Kind.File, "a.txt", size = 1234L)
    private val sticker = Sticker(8L, "https://example.test/8", "https://example.test/8.json", null, 100, 100, emptyList())

    private fun attachmentTest(
        check: suspend TestScope.(CommentsViewModel, FakeComments, List<List<CommentMedia>>) -> Unit,
    ) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val source = FakeComments()
        val repository = CommentRepository(backgroundScope, source, MutableStateFlow(false), source.pushes)
        val released = mutableListOf<List<CommentMedia>>()
        val model = CommentsViewModel(thread, 1, repository, {}, dispatcher) { released += it }
        try {
            check(model, source, released)
        } finally {
            model.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun offlineTextStickerAndMediaWaitInTheirOriginalOperationsUntilReady() = attachmentTest { model, source, released ->
        val ready = CompletableDeferred<Unit>()
        source.upload = { ready.await() }
        model.change(TextFieldValue("offline"))
        model.submit(ownsChannel = true)
        model.sendSticker(sticker, ownsChannel = true)
        model.sendGallery(album, "caption", ownsChannel = true)
        runCurrent()
        val pending = model.messages
        assertEquals(3, pending.size)
        assertTrue(pending.all { it.sending && it.asChannel })
        assertTrue(released.isEmpty())
        assertEquals(listOf(0f, 0f), model.uploads.value.values.single())
        val text = pending.single { it.text == "offline" }
        val media = pending.single { it.text == "caption" }
        val stickerRow = pending.single { it.sticker != null }
        assertEquals(pendingCid(text), source.sends.single().first)
        assertEquals(pendingCid(media), source.uploads.single().first)
        assertEquals(pendingCid(stickerRow), source.stickerCids.single())
        ready.complete(Unit)
        runCurrent()
        assertEquals(3, model.messages.size)
        assertTrue(model.messages.none { it.sending || it.failed })
        assertEquals(pending.map { it.id }.toSet(), model.messages.map { model.identityOf(it) }.toSet())
        assertEquals(listOf(album), released)
        assertEquals(1, source.sends.size)
        assertEquals(1, source.uploads.size)
        assertEquals(1, source.stickers.size)
    }

    @Test
    fun waitingTextAndStickerAskTheOperationToCancelAndKeepARefusedSend() = attachmentTest { model, source, _ ->
        val ready = CompletableDeferred<Unit>()
        var canStop = false
        var stops = 0
        source.upload = { transfer ->
            transfer.start({ Unit }, { stops++; canStop })
            ready.await()
        }
        model.change(TextFieldValue("waiting"))
        model.submit()
        model.sendSticker(sticker, false)
        runCurrent()
        val text = model.messages.single { it.sticker == null }
        val stickerRow = model.messages.single { it.sticker != null }
        assertFalse(model.cancelSend(text.id))
        assertEquals(2, model.messages.size)
        canStop = true
        assertTrue(model.cancelSend(text.id))
        assertTrue(model.cancelSend(stickerRow.id))
        assertEquals(3, stops)
        ready.complete(Unit)
        runCurrent()
        assertTrue(model.messages.isEmpty())
    }

    @Test
    fun unknownTextDeliveryDropsTheRowAndIsNotRetried() = attachmentTest { model, source, _ ->
        source.sendFailure = ApiException(ApiError.NotConnected, unknownDelivery = true)
        model.change(TextFieldValue("uncertain"))
        model.submit()
        val id = model.messages.single().id
        runCurrent()
        assertEquals(CommentNotice.UnknownDelivery, model.notices.first())
        assertTrue(model.messages.isEmpty())
        model.retry(id)
        runCurrent()
        assertEquals(1, source.sends.size)
    }

    @Test
    fun leavingAThreadCancelsWaitingOperationsAndReleasesPicks() = attachmentTest { model, source, released ->
        var stopped = 0
        source.upload = {
            try {
                awaitCancellation()
            } finally {
                stopped++
            }
        }
        model.change(TextFieldValue("offline"))
        model.submit()
        model.sendSticker(sticker, false)
        model.sendGallery(album, "", false)
        runCurrent()
        model.viewModelScope.cancel()
        runCurrent()
        assertEquals(3, stopped)
        assertEquals(listOf(album), released)
        assertTrue(model.uploads.value.isEmpty())
    }

    @Test
    fun theOwnersDefaultSignsPendingVideoAndTextAsTheChannelAndAnExplicitPersonalChoiceStaysPersonal() =
        attachmentTest { model, _, _ ->
            val video = listOf(album.last())
            model.sendGallery(video, "clip", ownsChannel = true)
            model.change(TextFieldValue("text"))
            model.submit(ownsChannel = true)
            model.writeAs(false)
            model.sendGallery(video, "personal clip", ownsChannel = true)
            model.change(TextFieldValue("personal text"))
            model.submit(ownsChannel = true)
            val items = buildItems(model.messages, 0, emptyList(), model::identityOf).filterIsInstance<MessageItem>()
            assertEquals(4, items.size)
            assertTrue(items.all { it.message.sending && it.message.senderId == 1L })
            assertEquals(
                mapOf("clip" to true, "text" to true, "personal clip" to false, "personal text" to false),
                items.associate { it.message.text to it.message.asChannel },
            )
        }

    @Test
    fun localAlbumAppearsBeforeUploadAndTheReceiptKeepsItsKeyAndTheNextDraft() = attachmentTest { model, source, released ->
        val answer = CompletableDeferred<Unit>()
        source.upload = {
            it.onProgress(listOf(0.35f, 0.35f))
            answer.await()
        }
        model.writeAs(false)
        model.sendGallery(album, " caption ", ownsChannel = true)
        val pending = model.messages.single()
        val cid = requireNotNull(pendingCid(pending))
        assertTrue(pending.sending)
        assertFalse(pending.asChannel)
        assertEquals(1L, pending.senderId)
        assertEquals("caption", pending.text)
        assertEquals(listOf(MediaKind.PHOTO, MediaKind.VIDEO), pending.media.map { it.kind })
        assertEquals(album.map { it.uri }, pending.media.map { it.url })
        assertEquals(pending.id, model.pendingAttachmentId)
        assertEquals(listOf(0f, 0f), model.uploads.value[cid])
        assertFalse(model.saving)
        assertNull(model.media)
        assertTrue(model.composer.text.isEmpty())
        assertTrue(source.uploads.isEmpty())
        fun key() = buildItems(model.messages, 0, emptyList(), model::identityOf).filterIsInstance<MessageItem>().single().key
        val key = key()
        model.change(TextFieldValue("next"))
        runCurrent()
        assertEquals(listOf(0.35f, 0.35f), model.uploads.value[cid])
        assertTrue(released.isEmpty())
        answer.complete(Unit)
        runCurrent()
        assertEquals(cid to false, source.uploads.single())
        assertEquals("52", model.messages.single().id)
        assertEquals(key, key())
        assertEquals("https://example.test/1.jpg", model.messages.single().media.single().url)
        assertEquals("next", model.composer.text)
        assertTrue(model.uploads.value.isEmpty())
        assertEquals(listOf(album), released)
    }

    @Test
    fun definiteFailureKeepsTheAlbumForOneManualRetryWithItsOriginalAuthorAndCid() = attachmentTest { model, source, released ->
        model.writeAs(false)
        source.sendFailure = ApiException(ApiError.NotConnected)
        model.sendGallery(album, " caption ", ownsChannel = true)
        runCurrent()
        val failed = model.messages.single()
        assertTrue(failed.failed)
        assertEquals(album.map { it.uri }, failed.media.map { it.url })
        assertTrue(model.uploads.value.isEmpty())
        assertTrue(released.isEmpty())
        assertEquals(CommentNotice.Failure(ApiError.NotConnected), model.notices.first())
        model.writeAs(true)
        source.sendFailure = null
        model.retry(failed.id)
        model.retry(failed.id)
        assertTrue(model.messages.single().sending)
        runCurrent()
        assertEquals(listOf(album, album), source.albums)
        assertEquals(source.uploads.first(), source.uploads.last())
        assertEquals(false, source.uploads.last().second)
        assertEquals("caption", model.messages.single().text)
        assertEquals(failed.id, model.identityOf(model.messages.single()))
        assertEquals(listOf(album), released)
        assertTrue(source.sends.isEmpty())
    }

    @Test
    fun unknownDeliveryDropsTheFileAndDoesNotOfferRetry() = attachmentTest { model, source, released ->
        model.writeAs(true)
        model.change(TextFieldValue("document"))
        model.attachDocument(document)
        source.sendFailure = ApiException(ApiError.Timeout, unknownDelivery = true)
        model.submit(true)
        val pending = model.messages.single()
        assertTrue(pending.asChannel)
        assertEquals("document", pending.text)
        assertEquals("a.txt", pending.file?.name)
        assertEquals(1234L, pending.file?.size)
        assertNull(model.media)
        assertTrue(model.composer.text.isEmpty())
        runCurrent()
        assertEquals(CommentNotice.UnknownDelivery, model.notices.first())
        assertTrue(model.messages.isEmpty())
        model.retry(pending.id)
        model.submit(true)
        runCurrent()
        assertEquals(true, source.uploads.single().second)
        assertEquals(listOf(listOf(document)), released)
        assertTrue(model.uploads.value.isEmpty())
        assertTrue(source.sends.isEmpty())
    }

    @Test
    fun discardReleasesOnlyTheFailedSendNotTheNextPick() = attachmentTest { model, source, released ->
        source.sendFailure = ApiException(ApiError.NotConnected)
        model.sendGallery(album, "", false)
        model.attachDocument(document)
        runCurrent()
        val failed = model.messages.single()
        model.discard(failed.id)
        model.discard(failed.id)
        model.retry(failed.id)
        runCurrent()
        assertEquals(listOf(album), released)
        assertEquals(listOf(document), model.media)
        assertTrue(model.messages.isEmpty())
        assertEquals(1, source.uploads.size)
    }

    @Test
    fun stickerShowsAtOnceAndRetriesAsAStickerWithoutStealingTheDraft() = attachmentTest { model, source, _ ->
        model.writeAs(true)
        model.change(TextFieldValue("draft"))
        source.sendFailure = ApiException(ApiError.NotConnected)
        model.sendSticker(sticker, true)
        val pending = model.messages.single()
        assertTrue(pending.sending && pending.asChannel)
        assertEquals(sticker.url, pending.sticker?.url)
        assertEquals(sticker.lottieUrl, pending.sticker?.lottieUrl)
        assertTrue(model.uploads.value.isEmpty())
        runCurrent()
        assertTrue(model.messages.single().failed)
        source.sendFailure = null
        model.retry(pending.id)
        runCurrent()
        assertEquals(listOf(8L to true, 8L to true), source.stickers)
        assertEquals("8", model.messages.single().sticker?.stickerId)
        assertEquals(pending.id, model.identityOf(model.messages.single()))
        assertEquals("draft", model.composer.text)
        assertTrue(source.sends.isEmpty())
    }

    @Test
    fun cancellationBeforeStartNeverCreatesAnOperation() = attachmentTest { model, source, released ->
        model.sendGallery(album, "", false)
        val id = model.messages.single().id
        assertTrue(model.cancelSend(id))
        assertFalse(model.cancelSend(id))
        runCurrent()
        assertTrue(model.messages.isEmpty())
        assertTrue(source.uploads.isEmpty())
        assertTrue(model.uploads.value.isEmpty())
        assertEquals(listOf(album), released)
        val transfer = CommentTransfer {}
        assertTrue(transfer.cancel())
        assertThrows(CancellationException::class.java) {
            transfer.start({ error("must not create") }, { true })
        }
    }

    @Test
    fun acceptedCancellationDropsOnlyItsOwnUploadAndWaitsForCleanup() = attachmentTest { model, source, released ->
        var stopped = 0
        var cleaned = false
        source.upload = { transfer ->
            transfer.start({ Unit }, { stopped++; true })
            try {
                awaitCancellation()
            } finally {
                cleaned = true
            }
        }
        model.sendGallery(album, "", false)
        val id = model.messages.single().id
        model.attachDocument(document)
        model.submit()
        runCurrent()
        assertEquals(2, model.uploads.value.size)
        assertTrue(model.cancelSend(id))
        assertFalse(model.cancelSend(id))
        assertEquals("a.txt", model.messages.single().file?.name)
        runCurrent()
        assertTrue(cleaned)
        assertEquals(1, stopped)
        assertEquals(listOf(album), released)
        assertEquals(setOf(pendingCid(model.messages.single())), model.uploads.value.keys)
    }

    @Test
    fun refusedCancellationKeepsTheRowUntilTheServerAnswers() = attachmentTest { model, source, released ->
        val answer = CompletableDeferred<Unit>()
        source.upload = { transfer ->
            transfer.start({ Unit }, { false })
            answer.await()
        }
        model.sendGallery(album, "", false)
        runCurrent()
        val pending = model.messages.single()
        assertFalse(model.cancelSend(pending.id))
        assertEquals(pending, model.messages.single())
        assertTrue(released.isEmpty())
        answer.complete(Unit)
        runCurrent()
        assertEquals("52", model.messages.single().id)
        assertEquals(listOf(album), released)
    }

    @Test
    fun anEchoBeforeAFailedReceiptConfirmsTheRowWithoutRetryOrDuplicate() = attachmentTest { model, source, released ->
        val answer = CompletableDeferred<Unit>()
        source.upload = { answer.await() }
        source.sendFailure = ApiException(ApiError.Timeout, unknownDelivery = true)
        model.start()
        model.sendGallery(album, "", false)
        runCurrent()
        val pending = model.messages.single()
        val echo = row(52).copy(sender = JsonPrimitive(1), cid = JsonPrimitive(source.uploads.single().first))
        source.pushes.emit(ServerPush.Comment(-7, 123, echo))
        runCurrent()
        assertEquals("52", model.messages.single().id)
        assertEquals(pending.id, model.identityOf(model.messages.single()))
        assertFalse(model.cancelSend(pending.id))
        answer.complete(Unit)
        runCurrent()
        assertEquals("52", model.messages.single().id)
        assertEquals(listOf(album), released)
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
            source.sendFailure = ApiException(ApiError.Rejected("declined"))
            model.change(TextFieldValue(" reply "))
            model.submit()
            assertTrue(model.messages.last().sending)
            assertEquals("51", model.messages.last().reply?.messageId)
            assertTrue(model.composer.text.isEmpty())
            runCurrent()
            val failed = model.messages.last()
            assertTrue(failed.failed)
            source.sendFailure = null
            model.retry(failed.id)
            model.retry(failed.id)
            runCurrent()
            assertEquals(2, source.sends.size)
            assertEquals(source.sends.first(), source.sends.last())
            assertEquals(51L, source.sends.last().second)
            val sent = model.messages.last()
            assertEquals("reply", sent.text)
            assertEquals("54", sent.id)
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
        val pushes = MutableSharedFlow<ServerPush>()
        var upload: suspend (CommentTransfer) -> Unit = {}
        val pages = mutableListOf<Long>()
        val subscriptions = mutableListOf<Boolean>()
        val sends = mutableListOf<Pair<Long, Long?>>()
        val uploads = mutableListOf<Pair<Long, Boolean?>>()
        val albums = mutableListOf<List<CommentMedia>>()
        val stickers = mutableListOf<Pair<Long, Boolean?>>()
        val stickerCids = mutableListOf<Long>()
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

        override suspend fun send(
            thread: CommentThread, cid: Long, text: String, replyTo: Long?, asChannel: Boolean?, transfer: CommentTransfer,
        ): ContentMessagePayload {
            sends += cid to replyTo
            upload(transfer)
            sendFailure?.let { throw it }
            return row(54).copy(sender = JsonPrimitive(1), text = text)
        }

        override suspend fun edit(thread: CommentThread, id: Long, text: String) =
            row(id.toInt()).copy(sender = JsonPrimitive(1), text = text, status = "EDITED")

        override suspend fun sendMedia(
            thread: CommentThread, cid: Long, media: List<CommentMedia>, caption: String, asChannel: Boolean?,
            transfer: CommentTransfer,
        ): ContentMessagePayload {
            assertEquals(this@CommentsViewModelTest.thread, thread)
            uploads += cid to asChannel
            albums += media
            upload(transfer)
            sendFailure?.let { throw it }
            return row(52).copy(
                sender = JsonPrimitive(1), text = caption,
                attaches = listOf(ContentAttachmentPayload(type = "PHOTO", baseUrl = "https://example.test/1.jpg")),
            )
        }

        override suspend fun sendSticker(
            thread: CommentThread, cid: Long, stickerId: Long, asChannel: Boolean?, transfer: CommentTransfer,
        ): ContentMessagePayload {
            stickers += stickerId to asChannel
            stickerCids += cid
            upload(transfer)
            sendFailure?.let { throw it }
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

        override suspend fun delete(thread: CommentThread, id: Long) = id == 54L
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
