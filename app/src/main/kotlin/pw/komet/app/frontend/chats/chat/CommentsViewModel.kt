package pw.komet.app.frontend.chats.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.core.coroutines.surviving
import pw.komet.app.data.chats.ChatReactionSettings
import pw.komet.app.data.chats.CommentRepository
import pw.komet.app.data.chats.CommentThread
import pw.komet.app.data.chats.CommentTransfer
import pw.komet.app.data.chats.MessagePreview
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.UploadProgressStore
import pw.komet.app.data.stickers.Sticker

internal enum class CommentPage { Loading, More, Retry, End }

internal sealed interface CommentNotice {
    data class Failure(val error: ApiError) : CommentNotice
    data object DeletedByUser : CommentNotice
    data object UnknownDelivery : CommentNotice
    data object Unreadable : CommentNotice
}

internal fun ChatMessage.canModerateAuthor(myId: Long) =
    senderId > 0L && senderId != myId && !asChannel && (id.toLongOrNull() ?: 0L) > 0L

internal class CommentTimeline(private val myId: Long, private val postId: Long) {
    private val rows = mutableMapOf<String, ChatMessage>()
    private val removed = mutableSetOf<String>()
    private val answered = mutableMapOf<String, String>()

    fun identityOf(message: ChatMessage) = answered[message.id] ?: message.id

    fun snapshot(): List<ChatMessage> =
        rows.values.sortedWith(compareBy<ChatMessage> { it.time }.thenBy { it.id })

    fun put(message: ChatMessage) {
        if (message.id !in removed) rows[message.id] = message
    }

    fun get(id: String) = rows[id]

    fun remove(id: String) {
        rows.remove(id)
        answered.remove(id)
        if (id.toLongOrNull() != null) removed += id
    }

    fun removeByUser(userId: Long) {
        rows.values.filter { it.senderId == userId && it.canModerateAuthor(myId) }.forEach { remove(it.id) }
    }

    fun reactions(id: String, info: ReactionInfoPayload, own: Boolean) {
        val current = rows[id] ?: return
        val reactions = info.counters.mapNotNull { item ->
            item.reaction?.takeIf { it.isNotEmpty() }?.let { MessageReaction(it, item.resolvedCount) }
        }
        put(current.copy(
            reactions = reactions,
            yourReaction = if (own) info.yourReaction else current.yourReaction?.takeIf { mine ->
                reactions.any { it.emoji == mine }
            },
        ))
    }

    fun merge(payload: ContentMessagePayload, sentCid: Long? = null, history: Map<String, ChatMessage>? = null): Boolean {
        val message = parseChatMessage(payload, commentPostId = postId) ?: return false
        if ((message.id.toLongOrNull() ?: 0L) <= 0L) return false
        val cid = sentCid ?: payload.cid.longValue()?.takeIf { message.senderId == myId }
        val pending = cid?.let { rows.remove("temp_$it") }
        if (pending != null && message.id !in removed) answered[message.id] = pending.id
        when {
            message.status == "REMOVED" -> remove(message.id)
            history != null && rows[message.id] != history[message.id] -> Unit
            else -> put(message.copy(keyboard = null, reply = message.reply ?: pending?.reply ?: rows[message.id]?.reply))
        }
        return true
    }
}

private class CommentAttachmentSend(
    val cid: Long,
    val pending: ChatMessage,
    val author: Boolean?,
    val picks: List<CommentMedia>,
    val stickerId: Long? = null,
)

internal class CommentsViewModel(
    private val thread: CommentThread,
    private val myId: Long,
    private val repository: CommentRepository,
    private val resolve: suspend (Set<Long>) -> Unit,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val releasePicks: (List<CommentMedia>) -> Unit = PickedMediaStore::releaseCommentMedia,
) : ViewModel() {
    private val timeline = CommentTimeline(myId, thread.postId)
    private val events = Channel<CommentNotice>(Channel.BUFFERED)
    val notices = events.receiveAsFlow()
    private val moderating = mutableSetOf<Long>()
    var messages by mutableStateOf<List<ChatMessage>>(emptyList())
        private set
    var page by mutableStateOf(CommentPage.Loading)
        private set
    var composer by mutableStateOf(TextFieldValue())
        private set
    var reply by mutableStateOf<ChatMessage?>(null)
        private set
    var editing by mutableStateOf<ChatMessage?>(null)
        private set
    var media by mutableStateOf<List<CommentMedia>?>(null)
        private set
    var pendingAttachmentId by mutableStateOf<String?>(null)
        private set
    private val retries = mutableMapOf<String, CommentAttachmentSend>()
    private val running = mutableMapOf<String, Pair<CommentTransfer, Job>>()
    private val progress = UploadProgressStore()
    val uploads = progress.slots
    fun identityOf(message: ChatMessage) = timeline.identityOf(message)
    var saving by mutableStateOf(false)
        private set
    var asChannel by mutableStateOf<Boolean?>(null)
        private set
    private var beforeEdit = TextFieldValue()
    private var started = false
    private var loading: Job? = null
    private var from = 0L
    private var lastCid = 0L

    fun start() {
        if (started) return
        started = true
        viewModelScope.launch {
            repository.updates(thread).collect { event ->
                surviving("comment push") {
                    when (event) {
                        is ServerPush.Comment -> {
                            if (!timeline.merge(event.message)) return@surviving
                            resolveNames(listOf(event.message))
                        }
                        is ServerPush.CommentsDeleted -> event.messageIds.forEach(timeline::remove)
                        is ServerPush.CommentReactions -> timeline.reactions(event.messageId, event.info, event.own)
                    }
                    publish()
                }
            }
        }
        viewModelScope.launch {
            repository.follow(thread) {
                loading?.cancel()
                from = timeline.snapshot().lastOrNull { it.id.toLongOrNull() != null }?.time ?: 0L
                load(refresh = true)
            }
        }
    }

    fun more() {
        if (page == CommentPage.More || page == CommentPage.Retry) load()
    }

    private fun load(refresh: Boolean = false) {
        page = CommentPage.Loading
        val cursor = from
        val before = if (refresh) messages.associateBy { it.id } else emptyMap()
        loading = viewModelScope.launch {
            val rows = request {
                withContext(worker) { repository.history(thread, cursor) }
            }
            if (rows == null) {
                page = CommentPage.Retry
                return@launch
            }
            val known = timeline.snapshot().mapTo(mutableSetOf()) { it.id }
            for (row in rows) surviving("comment history") { timeline.merge(row, history = before) }
            publish()
            val fresh = rows.count { row -> row.id.longValue()?.toString()?.let { it !in known } == true }
            val newest = rows.maxOfOrNull { it.resolvedTime } ?: 0L
            page = if (rows.size < CommentRepository.PAGE_SIZE || fresh == 0 || newest < cursor) {
                CommentPage.End
            } else {
                from = newest
                CommentPage.More
            }
            resolveNames(rows)
        }
    }

    private fun resolveNames(rows: List<ContentMessagePayload>) {
        val ids = rows.flatMap { listOfNotNull(it.resolvedSender, it.link?.message?.resolvedSender) }
            .filterTo(mutableSetOf()) { it > 0L && it != myId }
        if (ids.isNotEmpty()) viewModelScope.launch { surviving("comment authors") { resolve(ids) } }
    }

    private fun publish() {
        retries.keys.filter { timeline.get(it) == null }.forEach { id ->
            retries.remove(id)?.let { releasePicks(it.picks) }
        }
        messages = timeline.snapshot()
        if (reply?.let { timeline.get(it.id) == null } == true) reply = null
        if (editing?.let { timeline.get(it.id) == null } == true) cancelContext()
    }

    fun writeAs(channel: Boolean) {
        if (!saving) asChannel = channel
    }

    fun change(value: TextFieldValue) {
        if (!saving) composer = value
    }

    fun replyTo(message: ChatMessage) {
        if (saving || media != null) return
        cancelContext()
        reply = message
    }

    fun edit(message: ChatMessage) {
        if (saving || media != null || message.senderId != myId) return
        cancelContext()
        beforeEdit = composer
        editing = message
        composer = TextFieldValue(message.text, TextRange(message.text.length))
    }

    fun cancelContext() {
        if (saving) return
        if (editing != null) composer = beforeEdit
        editing = null
        reply = null
        releaseMedia()
    }

    private fun nextCid(now: Long = System.currentTimeMillis()): Long {
        lastCid = maxOf(now, lastCid + 1L)
        return lastCid
    }

    fun attachDocument(document: CommentMedia) {
        attach(listOf(document))
    }

    fun sendGallery(picks: List<CommentMedia>, caption: String, ownsChannel: Boolean) {
        if (!attach(picks)) return
        composer = TextFieldValue(caption, TextRange(caption.length))
        submit(ownsChannel)
    }

    private fun attach(picks: List<CommentMedia>): Boolean {
        if (saving || editing != null || reply != null || media != null || picks.size !in 1..CommentMedia.MAX_ITEMS) {
            releasePicks(picks.filterNot { it in media.orEmpty() })
            return false
        }
        media = picks
        return true
    }

    fun sendSticker(sticker: Sticker, ownsChannel: Boolean) {
        if (sticker.id <= 0L || saving || editing != null || reply != null || media != null) return
        enqueueAttachment(emptyList(), "", ownsChannel, sticker)
    }

    private fun enqueueAttachment(picks: List<CommentMedia>, caption: String, ownsChannel: Boolean, sticker: Sticker? = null) {
        val now = System.currentTimeMillis()
        val cid = nextCid(now)
        val author = asChannel?.takeIf { ownsChannel || !it }
        val pending = pendingChatMessage(
            cid, myId, caption, now,
            attachments = if (sticker != null) listOf(pendingSticker(sticker)) else picks.map(::pendingPick),
            asChannel = author ?: ownsChannel,
            commentPostId = thread.postId,
        )
        pendingAttachmentId = pending.id
        sendAttachment(CommentAttachmentSend(cid, pending, author, picks, sticker?.id))
    }

    private fun sendAttachment(send: CommentAttachmentSend) {
        val pending = send.pending
        val id = pending.id
        val cid = send.cid
        val transfer = CommentTransfer { progress.report(cid, it) }
        if (send.picks.isNotEmpty()) progress.report(cid, List(send.picks.size) { 0f })
        timeline.put(pending)
        publish()
        var keep = false
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            fun failed(notice: CommentNotice) {
                if (timeline.get(id) == null) return
                if (notice == CommentNotice.UnknownDelivery) {
                    timeline.remove(id)
                } else {
                    keep = true
                    retries[id] = send
                    timeline.put(pending.copy(status = "error"))
                }
                events.trySend(notice)
            }
            try {
                val receipt = if (send.stickerId != null) {
                    repository.sendSticker(thread, cid, send.stickerId, send.author)
                } else {
                    repository.sendMedia(thread, cid, send.picks, pending.text, send.author, transfer)
                }
                if (!timeline.merge(receipt, sentCid = cid)) failed(CommentNotice.UnknownDelivery)
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                failed(CommentNotice.Failure(ApiError.NotConnected))
            } catch (e: ApiException) {
                if (e.unknownDelivery || e.error == ApiError.MalformedResponse) {
                    failed(CommentNotice.UnknownDelivery)
                } else {
                    failed(CommentNotice.Failure(e.error))
                }
            } catch (_: Exception) {
                failed(CommentNotice.Unreadable)
            } finally {
                running.remove(id)
                publish()
            }
        }
        if (send.picks.isNotEmpty()) {
            running[id] = transfer to job
            job.invokeOnCompletion {
                progress.clear(cid)
                if (!keep) releasePicks(send.picks)
            }
        }
        job.start()
    }

    fun cancelSend(id: String): Boolean {
        if (timeline.get(id)?.sending != true) return false
        val (transfer, job) = running[id] ?: return false
        if (!transfer.cancel()) return false
        running.remove(id)
        timeline.remove(id)
        job.cancel()
        publish()
        return true
    }

    private fun releaseMedia() {
        media?.let(releasePicks)
        media = null
    }

    override fun onCleared() {
        releaseMedia()
        retries.values.forEach { releasePicks(it.picks) }
        retries.clear()
    }

    fun submit(ownsChannel: Boolean = false) {
        if (saving) return
        val text = composer.text.trim()
        val pick = media
        if (pick != null) {
            media = null
            composer = TextFieldValue()
            enqueueAttachment(pick, text, ownsChannel)
            return
        }
        if (text.isEmpty()) return
        val edit = editing
        if (edit != null) {
            val id = edit.id.toLongOrNull() ?: return
            saving = true
            viewModelScope.launch {
                val success = request {
                    val result = repository.edit(thread, id, text)
                    if (!timeline.merge(result)) throw ApiException(ApiError.MalformedResponse)
                    publish()
                }
                saving = false
                if (success != null) cancelContext()
            }
            return
        }
        val now = System.currentTimeMillis()
        val cid = nextCid(now)
        val quote = reply?.let {
            ReplyPreview(it.id, it.senderId, it.text, it.formats, it.attachPreview ?: MessagePreview.Empty, it.time)
        }
        composer = TextFieldValue()
        reply = null
        val author = asChannel?.takeIf { ownsChannel || !it }
        send(ChatMessage("temp_$cid", myId, text, now, "sending", null, null, quote, null, asChannel = author ?: ownsChannel), author)
    }

    private fun send(pending: ChatMessage, author: Boolean? = pending.asChannel) {
        val cid = pending.id.removePrefix("temp_").toLong()
        timeline.put(pending)
        publish()
        viewModelScope.launch {
            val sent = request {
                val result = repository.send(thread, cid, pending.text, pending.reply?.messageId?.toLong(), author)
                if (!timeline.merge(result, sentCid = cid)) throw ApiException(ApiError.MalformedResponse)
            }
            if (sent == null && timeline.get(pending.id) != null) timeline.put(pending.copy(status = "error"))
            publish()
        }
    }

    fun retry(id: String) {
        val failed = timeline.get(id)?.takeIf { it.failed } ?: return
        val attachment = retries.remove(id)
        if (attachment != null) sendAttachment(attachment) else send(failed.copy(status = "sending"))
    }

    fun discard(id: String) {
        if (timeline.get(id)?.failed != true) return
        timeline.remove(id)
        publish()
    }

    fun delete(message: ChatMessage) {
        val id = message.id.toLongOrNull() ?: return
        viewModelScope.launch {
            request {
                repository.delete(thread, id)
                timeline.remove(message.id)
                publish()
            }
        }
    }

    fun deleteByUser(message: ChatMessage, isAdmin: Boolean) {
        if (!isAdmin || !message.canModerateAuthor(myId)) return
        val userId = message.senderId
        if (timeline.get(message.id)?.senderId != userId || !moderating.add(userId)) return
        viewModelScope.launch {
            try {
                request {
                    repository.deleteByUser(thread, userId, message.id.toLong())
                    timeline.removeByUser(userId)
                    publish()
                    events.send(CommentNotice.DeletedByUser)
                }
            } finally {
                moderating.remove(userId)
            }
        }
    }

    fun react(message: ChatMessage, emoji: String) {
        val id = message.id.toLongOrNull() ?: return
        val mine = message.yourReaction?.let(ChatReactionSettings::normalize)
        val reaction = emoji.takeUnless { ChatReactionSettings.normalize(it) == mine }
        viewModelScope.launch {
            request {
                val info = repository.react(thread, id, reaction)
                timeline.reactions(message.id, info, own = true)
                publish()
            }
        }
    }

    private suspend fun <T> request(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        events.send(CommentNotice.Failure(ApiError.NotConnected))
        null
    } catch (e: Exception) {
        events.send(CommentNotice.Failure((e as? ApiException)?.error ?: ApiError.MalformedResponse))
        null
    }
}
