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
import pw.komet.app.data.chats.MessagePreview

internal enum class CommentPage { Loading, More, Retry, End }

internal class CommentTimeline(private val myId: Long) {
    private val rows = mutableMapOf<String, ChatMessage>()
    private val removed = mutableSetOf<String>()

    fun snapshot(): List<ChatMessage> =
        rows.values.sortedWith(compareBy<ChatMessage> { it.time }.thenBy { it.id })

    fun put(message: ChatMessage) {
        if (message.id !in removed) rows[message.id] = message
    }

    fun get(id: String) = rows[id]

    fun remove(id: String) {
        rows.remove(id)
        if (id.toLongOrNull() != null) removed += id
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
        val message = parseChatMessage(payload) ?: return false
        if (message.id.toLongOrNull() == null) return false
        val cid = sentCid ?: payload.cid.longValue()?.takeIf { message.senderId == myId }
        val pending = cid?.let { rows.remove("temp_$it") }
        when {
            message.status == "REMOVED" -> remove(message.id)
            history != null && rows[message.id] != history[message.id] -> Unit
            else -> put(message.copy(keyboard = null, reply = message.reply ?: pending?.reply ?: rows[message.id]?.reply))
        }
        return true
    }
}

internal class CommentsViewModel(
    private val thread: CommentThread,
    private val myId: Long,
    private val repository: CommentRepository,
    private val resolve: suspend (Set<Long>) -> Unit,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val timeline = CommentTimeline(myId)
    private val errors = Channel<ApiError>(Channel.BUFFERED)
    val failures = errors.receiveAsFlow()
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
        messages = timeline.snapshot()
        if (reply?.let { timeline.get(it.id) == null } == true) reply = null
        if (editing?.let { timeline.get(it.id) == null } == true) cancelContext()
    }

    fun writeAs(channel: Boolean) {
        asChannel = channel
    }

    fun change(value: TextFieldValue) {
        if (!saving) composer = value
    }

    fun replyTo(message: ChatMessage) {
        if (saving) return
        cancelContext()
        reply = message
    }

    fun edit(message: ChatMessage) {
        if (saving || message.senderId != myId) return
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
    }

    fun submit(ownsChannel: Boolean = false) {
        val text = composer.text.trim()
        if (text.isEmpty() || saving) return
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
        val cid = maxOf(now, lastCid + 1L)
        lastCid = cid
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
        send(failed.copy(status = "sending"))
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
        errors.send(ApiError.NotConnected)
        null
    } catch (e: Exception) {
        errors.send((e as? ApiException)?.error ?: ApiError.MalformedResponse)
        null
    }
}
