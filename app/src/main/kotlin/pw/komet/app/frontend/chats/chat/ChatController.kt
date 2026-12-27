package pw.komet.app.frontend.chats.chat

import pw.komet.app.core.push.AppVisibility
import pw.komet.app.core.database.markDeletedAll
import pw.komet.app.core.coroutines.surviving
import pw.komet.app.data.crypto.ImageEncryption
import android.content.Context

import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import pw.komet.app.ui.format.TextFormat
import pw.komet.app.ui.format.FormatRange
import pw.komet.app.data.chats.ChatMember
import pw.komet.app.ui.format.ComposerFormatting
import pw.komet.app.backend.protocol.MessageElementPayload
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.backend.Api
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.data.chats.ChatReactionSettings
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.core.database.MessageEntity
import pw.komet.app.core.database.OutboxEntity
import pw.komet.app.data.media.AttachmentBatches
import pw.komet.app.data.chats.Poll
import pw.komet.app.data.chats.PollAnswer
import pw.komet.app.data.contacts.ContactEntry
import pw.komet.app.frontend.chats.chat.attach.PollDraft
import pw.komet.app.frontend.chats.info.ContactProfileInfo
import pw.komet.app.frontend.chats.info.parseContactProfiles
import pw.komet.app.data.media.PendingAttachment
import pw.komet.app.data.animoji.Animoji
import pw.komet.app.data.stickers.Sticker
import pw.komet.app.data.media.PendingAttachmentKind
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.VoiceWave
import pw.komet.app.data.media.decodeAttachments
import pw.komet.app.data.chats.ChatActivity
import pw.komet.app.data.chats.ChatEntityMapper
import pw.komet.app.data.chats.ChatMeta
import pw.komet.app.data.chats.PinnedMessage
import pw.komet.app.data.chats.HistoryGap
import pw.komet.app.data.crypto.Decryption
import pw.komet.app.data.crypto.E2eeEncryption
import pw.komet.app.data.crypto.E2eePhoto
import pw.komet.app.data.media.VideoSources
import pw.komet.app.data.crypto.Encryption
import pw.komet.app.data.crypto.MAX_ENCRYPTED_MESSAGE_LENGTH
import java.io.File

enum class EncryptionFailure { NoKey, TooLong, AwaitingPeer, Failed, PhotoNoKey, PhotoFailed, VideoRefused, FileRefused }

enum class PinResult { Pinned, Unpinned, Failed }

/** CHAT_HISTORY (49), pulled out so paging can be driven without a server in tests. */
fun interface HistorySource {
    suspend fun page(
        chatId: Long,
        from: Long,
        backward: Int,
        forward: Int,
    ): List<ContentMessagePayload>?
}

/** Owned by the navigator entry's ViewModelStore, so it is cleared when the chat pops. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatController(
    private val account: AccountSession,
    val chatId: Long,
    private val history: HistorySource = account.historySource,
) : ViewModel() {
    private val messageDao = account.database.messages()
    private val outbox = account.outbox
    private val crypto = account.crypto
    private val window = MutableStateFlow(INITIAL_PAGE)

    val myId: Long = account.accountId
    /** Follows the chat row: a picture or title set after the chat opened (a just-created one) shows at once. */
    var meta: ChatMeta? by mutableStateOf(account.chats.meta(chatId))
        private set

    /** The chat row owns the pin, so the bar follows it instead of the message list. */
    val pinned: StateFlow<PinnedMessage?> = account.chats.metaFlow(chatId)
        .map { it?.visiblePin }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), meta?.visiblePin)

    var messages by mutableStateOf<List<ChatMessage>>(emptyList())
        private set

    /** Mirrors the outbox's per-file upload fractions so a bubble can redraw its ring. */
    private var uploads by mutableStateOf<Map<Long, List<Float>>>(emptyMap())
    var loading by mutableStateOf(true)
        private set

    /**
     * The newest page has come from the server (or could not). Until then the stored history
     * may be days old, and whatever it says about where the unread messages start is not to be
     * trusted: the screen waits for this before giving up on the separator.
     */
    var freshLoaded by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var hasMoreHistory by mutableStateOf(true)
        private set

    /** The country and joining month of a dialog's peer who is not in the address book. */
    var peerCard by mutableStateOf<PeerCard?>(null)
        private set
    var stranger by mutableStateOf<ContactProfileInfo?>(null)
        private set

    fun dismissNonContactBar() {
        stranger = null
        account.scope.launch { account.chatActions.hideNonContactBar(chatId) }
    }

    /** What is typed, plus where the cursor is: the format menu acts on the selection. */
    var composer by mutableStateOf(TextFieldValue())
        private set
    private var composerClaimed = false
    private val composerLock = Any()

    /**
     * The formatting the composer put on the text. Kept out of Compose state so the editing
     * rules stay testable; [formattingRevision] is what the UI observes instead.
     */
    val formatting = ComposerFormatting()

    /** Mentions are a group thing; a dialog has nobody to pick from. */
    private val mentionsEnabled: Boolean
        get() = account.chats.meta(chatId)?.type == "CHAT"

    val mentions = MentionPanelState(viewModelScope, chatId, account.members, myId)

    var formattingRevision by mutableStateOf(0)
        private set

    /** Non-null while the composer is answering a message. */
    var replyTo by mutableStateOf<ChatMessage?>(null)
        private set

    /** The id the text just sent shows under while it waits, for the bubble's flight in. */
    var sentFlightId by mutableStateOf<String?>(null)
        private set

    fun flightLanded() {
        sentFlightId = null
    }

    /**
     * The pending id a sent message showed under, kept by the server's answer, so the list keeps
     * one row across the swap instead of recreating it mid-flight.
     */
    fun identityOf(message: ChatMessage): String =
        outbox.pendingCidOf(message.id)?.let { "$PENDING_PREFIX$it" } ?: message.id

    /** Non-null while the composer is rewriting one of our own messages. */
    var editing by mutableStateOf<ChatMessage?>(null)
        private set

    var selected by mutableStateOf<Set<String>>(emptySet())
        private set

    val selecting: Boolean get() = selected.isNotEmpty()

    var otherReadTime by mutableStateOf(0L)
        private set
    var otherPresenceStatus by mutableStateOf(0)
        private set
    var otherPresenceSeen by mutableStateOf(0L)
        private set

    val unreadCount: Int = meta?.unreadCount ?: 0
    /** The account's own read mark as the chat opened: what came after it is what was unread. */
    val ownReadMark: Long = meta?.participants?.get(myId) ?: 0L

    /** The newest message the chat had when its first fresh page came; the device's clock may disagree with the server's. */
    private var anchorCeiling by mutableStateOf(Long.MAX_VALUE)

    /**
     * Where the "unread" separator goes. An account that has never marked this chat read
     * has no mark to use, so the anchor is counted back from the newest message the chat held
     * when it opened ([anchorCeiling]) — counted from the newest of all, every arrival and every
     * own send moved the separator one message down.
     */
    val unreadAnchorTime: Long by derivedStateOf {
        val before = messages.filter { it.time <= anchorCeiling }
        when {
            unreadCount <= 0 -> 0L
            ownReadMark > 0L -> ownReadMark
            before.isEmpty() -> 0L
            unreadCount < before.size -> before[before.size - unreadCount - 1].time
            else -> before.first().time - 1
        }
    }

    /** The chat's reaction rules, the original's `_reactionSettings`; null where none are known (every reaction offered). */
    var reactionSettings by mutableStateOf<ChatReactionSettings?>(null)
        private set

    init {
        viewModelScope.launch {
            account.chats.metaFlow(chatId).collect { fresh ->
                if (fresh == null) return@collect
                meta = fresh
                val peers = fresh.participants.filterKeys { it != myId }.values.maxOrNull() ?: 0L
                if (peers > otherReadTime) otherReadTime = peers
            }
        }
        viewModelScope.launch {
            account.chatAdmin.reactionSettingsFlow(chatId).collect { reactionSettings = it }
        }
        viewModelScope.launch {
            Api.authorized.first { it }
            account.chats.resolveUnknownDialog(chatId)
            val dialog = account.chats.meta(chatId)?.takeIf { it.type == "DIALOG" } ?: return@launch
            val peer = (dialog.otherId ?: (chatId xor myId)).takeIf { it > 0 && it != myId } ?: return@launch
            fetchPresence(peer)
            loadPeerCard(peer)
        }
        viewModelScope.launch {
            account.chats.payloadFlow(chatId)
                .filter { it?.type == "CHAT" || it?.type == "CHANNEL" }
                .map { it?.reactions }
                .distinctUntilChanged()
                .collect { state ->
                    Api.authorized.first { it }
                    account.chatAdmin.syncReactions(chatId, state)
                }
        }
        otherReadTime = meta?.participants
            ?.filterKeys { it != myId }
            ?.values?.maxOrNull() ?: 0L
    }

    fun start() {
        if (started) return
        started = true
        /**
         * The read is asynchronous, so a draft must never land on top of what was typed: the
         * draft and the keyboard race for [composerClaimed] under [composerLock], and the check
         * and the write happen inside it on both sides. An atomic flag alone still let a draft
         * that had claimed it write after a keystroke had landed.
         */
        viewModelScope.launch {
            val stored = account.drafts.draft(chatId).orEmpty()
            if (stored.isEmpty()) return@launch
            synchronized(composerLock) {
                if (!composerClaimed) {
                    composerClaimed = true
                    setComposerText(stored)
                }
            }
        }
        viewModelScope.launch { gaps = account.historyGaps.gaps(chatId) }
        viewModelScope.launch { observeStoredMessages() }
        /**
         * Every time the session is authorized again the newest page is asked for once more,
         * as the original's `reloadAfterReconnect` does: what arrived while the connection was
         * down never came as a push.
         */
        viewModelScope.launch {
            var initial = true
            Api.authorized.collect { authorized ->
                if (!authorized) return@collect
                loadHistory(initial)
                initial = false
            }
        }
        viewModelScope.launch { subscribePushes() }
        /** One ask per open, as the original does: the queue lives on the server. */
        viewModelScope.launch {
            Api.authorized.first { it }
            hasScheduled = account.scheduled.list(chatId).isNotEmpty()
        }
        viewModelScope.launch { crypto.warmKey(chatId) }
        viewModelScope.launch { outbox.progress.slots.collect { uploads = it } }
    }

    /**
     * The list the screen renders: stored history plus anything still in the outbox, so a
     * message the user sent survives process recreation instead of vanishing.
     */
    private suspend fun observeStoredMessages() {
        combine(
            window.flatMapLatest { messageDao.observeLatest(myId, chatId, it) },
            outbox.observeChat(chatId),
            crypto.revision,
            snapshotFlow { dialogPeer },
        ) { stored, pending, revision, peer ->
            val history = parseRows(stored.asReversed(), revision to peer)
            history + pending.filterNot { outbox.wasAnswered(it.cid) }.map { decrypted(pendingMessage(it)) }
        }.flowOn(Dispatchers.Default).collect { merged ->
            messages = merged
            if (merged.isNotEmpty()) loading = false
        }
    }

    /**
     * A row whose payload has not changed keeps the instance it produced before, so its
     * bubble can skip recomposing. Rebuilding the map each time prunes rows that left the
     * window. Storing unchanged history — every history page and every reconnect rewrites
     * rows the cache already holds — would otherwise rebuild every visible bubble.
     */
    private suspend fun parseRows(rows: List<MessageEntity>, revision: Any): List<ChatMessage> {
        if (parsedRevision != revision) {
            parsedRevision = revision
            parsed = emptyMap()
        }
        val next = HashMap<String, Pair<String, ChatMessage>>(rows.size)
        val out = ArrayList<ChatMessage>(rows.size)
        for (row in rows) {
            val reused = parsed[row.id]?.takeIf { it.first == row.payload }?.second
            val message = reused
                ?: parseChatMessage(ChatEntityMapper.toMessagePayload(row))?.let { decrypted(it) }
                ?: continue
            next[row.id] = row.payload to message
            out.add(message)
        }
        parsed = next
        return out
    }

    /**
     * Ciphertext is what the outbox and the cache hold, so the plaintext is produced here,
     * once per row, and travels with the memoised message the bubble renders.
     */
    /** A dialog's other side: only its texts may start or move an end-to-end session. */
    private val dialogPeer: Long?
        get() = meta?.takeIf { it.type == "DIALOG" }?.otherId?.takeIf { it > 0 && it != myId }

    private suspend fun decrypted(message: ChatMessage): ChatMessage {
        val peer = dialogPeer
        if (peer == null && !crypto.isEnabled(chatId) && !crypto.e2ee.isOn(chatId)) return message
        val reply = message.reply?.let { quote ->
            when (val text = crypto.decrypt(chatId, quote.text, quote.senderId, peer)) {
                is Decryption.Text -> quote.copy(
                    text = text.value,
                    formats = emptyList(),
                    encryption = MessageEncryption.Decrypted,
                )
                Decryption.WrongKey -> quote.copy(
                    text = "",
                    formats = emptyList(),
                    encryption = MessageEncryption.WrongKey,
                )
                is Decryption.Ticket -> quote.copy(
                    text = "",
                    formats = emptyList(),
                    encryption = MessageEncryption.Decrypted,
                )
                Decryption.Plain -> quote
            }
        }
        return when (val text = crypto.decrypt(chatId, message.text, message.senderId, peer)) {
            is Decryption.Text -> message.copy(
                text = text.value,
                formats = emptyList(),
                reply = reply,
                encryption = MessageEncryption.Decrypted,
            )
            Decryption.WrongKey -> message.copy(
                text = "",
                formats = emptyList(),
                reply = reply,
                encryption = MessageEncryption.WrongKey,
            )
            is Decryption.Ticket -> message.copy(
                text = "",
                formats = emptyList(),
                reply = reply,
                encryption = MessageEncryption.Decrypted,
                photoTicket = text.ticket,
            )
            Decryption.Plain -> message.copy(reply = reply)
        }
    }

    private fun pendingMessage(entry: OutboxEntity) = ChatMessage(
        id = "$PENDING_PREFIX${entry.cid}",
        senderId = myId,
        text = entry.text,
        time = entry.createdAt,
        status = if (entry.failed) "error" else "sending",
        attachPreview = null,
        control = null,
        reply = null,
        forwarded = null,
        media = decodeAttachments(entry.attachments)
            .filter { it.kind in PENDING_MEDIA_KINDS }
            .map(::pendingMedia),
        file = decodeAttachments(entry.attachments)
            .firstOrNull { it.kind == PendingAttachmentKind.FILE }
            ?.let { FileAttach(fileId = 0L, name = it.name, size = it.size) },
        voice = decodeAttachments(entry.attachments)
            .firstOrNull { it.kind == PendingAttachmentKind.VOICE }
            ?.let { VoiceAttach(audioId = 0L, url = null, durationMs = it.durationMs, wave = it.wave) },
        sticker = decodeAttachments(entry.attachments)
            .firstOrNull { it.kind == PendingAttachmentKind.STICKER }
            ?.let { StickerAttach(url = it.uri, lottieUrl = it.lottieUrl, stickerId = it.stickerId.toString()) },
        poll = decodeAttachments(entry.attachments)
            .firstOrNull { it.kind == PendingAttachmentKind.POLL }
            ?.let(::pendingPoll),
        contact = decodeAttachments(entry.attachments)
            .firstOrNull { it.kind == PendingAttachmentKind.CONTACT }
            ?.let {
                ContactCardAttach(
                    contactId = it.contactId,
                    firstName = null,
                    lastName = null,
                    name = it.name,
                    phone = null,
                    photoUrl = it.uri.ifEmpty { null },
                )
            },
        location = decodeAttachments(entry.attachments)
            .firstOrNull { it.kind == PendingAttachmentKind.LOCATION }
            ?.let { LocationAttach(it.latitude, it.longitude, it.zoom, title = null, address = null) },
    )

    private fun pendingPoll(attachment: PendingAttachment) = PollAttach(
        pollId = 0L,
        title = attachment.name,
        draft = Poll(
            pollId = 0L,
            title = attachment.name,
            settings = attachment.pollSettings,
            answers = attachment.pollAnswers.mapIndexed { index, text -> PollAnswer(index.toLong(), text) },
        ),
    )

    /**
     * The picker's own address is what the tile draws from, so the photo is on screen
     * before a byte of it has been uploaded.
     */
    private fun pendingMedia(attachment: PendingAttachment) = when (attachment.kind) {
        PendingAttachmentKind.VIDEO, PendingAttachmentKind.VIDEO_NOTE -> MediaAttach(
            kind = MediaKind.VIDEO,
            url = null,
            previewBytes = null,
            width = attachment.width,
            height = attachment.height,
            videoId = 0L,
            videoToken = null,
            thumbnailUrl = attachment.thumbnailUri,
            durationMs = attachment.durationMs,
            isNote = attachment.kind == PendingAttachmentKind.VIDEO_NOTE,
        )
        else -> MediaAttach(
            kind = MediaKind.PHOTO,
            url = attachment.uri,
            previewBytes = null,
            width = attachment.width,
            height = attachment.height,
            videoId = 0L,
            videoToken = null,
            thumbnailUrl = null,
            durationMs = 0L,
            isNote = false,
        )
    }

    /** How far a queued send has got, per attached file; empty once it is answered. */
    fun uploadProgress(message: ChatMessage): List<Float>? =
        pendingCid(message)?.let { uploads[it] }

    private suspend fun loadHistory(initial: Boolean) {
        val newestStored = messageDao.newestTime(myId, chatId)
        val rows = history.page(
            chatId,
            from = System.currentTimeMillis() + DAY_MILLIS,
            backward = INITIAL_PAGE,
            forward = 0,
        )
        if (rows != null) {
            if (initial) hasMoreHistory = rows.size >= INITIAL_PAGE
            store(rows)
            resolveSenders(rows)
            HistoryGap.behindLatestPage(newestStored, rows.map { it.resolvedTime }, INITIAL_PAGE)?.let(::openGap)
            if (initial) revealFirstUnread(rows.map { it.resolvedTime })
        }
        loading = false
        if (initial) {
            messageDao.latest(myId, chatId, 1).firstOrNull()?.let { anchorCeiling = it.time }
            freshLoaded = true
        }
        markRead()
    }

    fun loadMore() {
        if (loadingMore) return
        viewModelScope.launch { loadOlderPage() }
    }

    /**
     * Renders more of what is already stored before asking the server for anything: the
     * window and the stored history are two different depths, and a cache deeper than the
     * window would otherwise be unreachable — every fetch would return known rows and read
     * as "no more history".
     */
    private suspend fun loadOlderPage(): Boolean {
        val stored = messageDao.count(myId, chatId)
        if (window.value < stored) {
            window.value += PAGE
            return true
        }
        if (!hasMoreHistory) return false
        val oldest = messageDao.oldestTime(myId, chatId) ?: return false
        loadingMore = true
        try {
            window.value += PAGE
            val rows = history.page(chatId, from = oldest, backward = PAGE, forward = 0)
                ?: return false
            store(rows)
            resolveSenders(rows)
            val grew = messageDao.count(myId, chatId) > stored
            if (!grew) hasMoreHistory = false
            return grew
        } finally {
            loadingMore = false
        }
    }

    private val encryptedSearch = EncryptedSearch { before, limit ->
        messageDao.before(account.accountId, chatId, before, limit).mapNotNull { row ->
            val message = parseChatMessage(ChatEntityMapper.toMessagePayload(row)) ?: return@mapNotNull null
            val text = when (val opened = crypto.decrypt(chatId, message.text, message.senderId, dialogPeer)) {
                is Decryption.Text -> opened.value
                Decryption.Plain -> message.text
                Decryption.WrongKey, is Decryption.Ticket -> null
            }
            SearchCandidate(message.id, message.senderId, message.time, text?.takeIf { it.isNotEmpty() })
        }
    }

    /** MSG_SEARCH matches what the server holds, which in an encrypted chat is ciphertext. */
    val search = ChatSearch(
        viewModelScope,
        search = { query, marker ->
            if (crypto.isEnabled(chatId)) {
                encryptedSearch.search(query, marker)
            } else {
                account.messageSearch.search(chatId, query, marker)
            }
        },
        onOpen = { if (!crypto.isEnabled(chatId)) account.messageSearch.opened(chatId) },
    )

    /** The message the list should bring into view; cleared by the screen once it has. */
    var scrollTarget by mutableStateOf<String?>(null)
        private set

    /** Flashed after a jump so the eye finds the message among its neighbours. */
    var highlighted by mutableStateOf<String?>(null)
        private set

    /**
     * Where the reader was before following a quote or a search hit. The scroll-down
     * button walks back through it instead of dropping straight to the newest message.
     */
    private val returnStack = mutableStateListOf<String>()

    /** Holes in the stored history, rendered as a separator the reader can see and fill. */
    var gaps by mutableStateOf<List<HistoryGap>>(emptyList())
        private set

    val hasReturnAnchor: Boolean get() = returnStack.isNotEmpty()

    /** False when the message is older than the history we are willing to walk back. */
    suspend fun jump(messageId: String, time: Long, from: String?): Boolean {
        if (!reveal(messageId, time)) return false
        if (from != null && from != messageId) returnStack.add(from)
        scrollTarget = messageId
        flash(messageId)
        return true
    }

    /**
     * Telegram's jump to a date: the history around the start of that day is fetched, and the
     * first message on or after it is shown — or the newest, for a day after the last message.
     */
    suspend fun jumpToDate(dayStart: Long): Boolean {
        loadMessageWindow(dayStart)
        val target = messageDao.firstFrom(myId, chatId, dayStart)
            ?: messageDao.latest(myId, chatId, 1).firstOrNull()
            ?: return false
        return jump(target.id, target.time, null)
    }

    fun popReturnAnchor(): String? {
        val anchor = returnStack.removeLastOrNull() ?: return null
        scrollTarget = anchor
        return anchor
    }

    fun scrollHandled() {
        scrollTarget = null
    }

    /**
     * Brings the message into the rendered window: from the cache when it is there, from a
     * window fetched around it when its time is known, and only otherwise by paging back,
     * which is the slow path a message with no known time leaves us.
     */
    private suspend fun reveal(messageId: String, time: Long): Boolean {
        var stored = messageDao.byId(myId, messageId)
        if (stored == null && time > 0) {
            loadMessageWindow(time)
            stored = messageDao.byId(myId, messageId)
        }
        var pages = 0
        while (stored == null && pages < WALK_PAGES && hasMoreHistory) {
            pages++
            if (!loadOlderPage()) break
            stored = messageDao.byId(myId, messageId)
            if (stored != null) break
            val oldest = messageDao.oldestTime(myId, chatId) ?: break
            if (time > 0 && oldest < time) break
        }
        val target = stored?.takeIf { it.chatId == chatId && !it.deleted } ?: return false
        val depth = messageDao.depthOf(myId, chatId, target.time, target.id)
        if (depth > window.value) window.value = depth + PAGE
        return true
    }

    /**
     * More unread messages than the newest page holds: the first of them lies in the hole
     * behind it, so the history around the read mark is fetched too — the hole is split around
     * it — and the rendered window is widened to reach it, letting the chat open on the
     * separator instead of at the bottom.
     */
    private suspend fun revealFirstUnread(pageTimes: List<Long>) {
        if (unreadCount <= 0 || ownReadMark <= 0L || pageTimes.size < INITIAL_PAGE) return
        if (pageTimes.min() <= ownReadMark) return
        val window = loadMessageWindow(ownReadMark) ?: return
        val oldest = messageDao.firstFrom(myId, chatId, window.first) ?: return
        val depth = messageDao.depthOf(myId, chatId, oldest.time, oldest.id)
        if (depth > this.window.value) this.window.value = depth + PAGE
    }

    /** A hole a fetched slice landed inside becomes the two holes on either side of it. */
    private fun splitGapsAround(oldest: Long, newest: Long) {
        val next = gaps.flatMap { gap ->
            if (gap.edgeTime >= newest || gap.tailTime <= oldest) {
                listOf(gap)
            } else {
                listOf(HistoryGap(gap.edgeTime, oldest), HistoryGap(newest, gap.tailTime))
            }
        }
        if (next != gaps) updateGaps(next)
    }

    /**
     * A slice around [time] instead of every page down to it. What it does not reach stays
     * a recorded hole, so the list can say so rather than pretend the two blocks are one; a hole
     * the slice landed inside is split around it, or no message pair would straddle it any more
     * and its separator vanished — and with it any way to fill it.
     * The answer is the slice's oldest and newest times, null when nothing came.
     */
    private suspend fun loadMessageWindow(time: Long): LongRange? {
        val oldestBefore = messageDao.oldestTime(myId, chatId)
        val rows = history.page(
            chatId,
            from = time + 1,
            backward = JUMP_WINDOW_BEFORE + 1,
            forward = JUMP_WINDOW_AFTER,
        )
        if (rows.isNullOrEmpty()) return null
        store(rows)
        resolveSenders(rows)
        val newest = rows.maxOf { it.resolvedTime }
        val oldest = rows.minOf { it.resolvedTime }
        splitGapsAround(oldest, newest)
        if (oldestBefore != null && newest < oldestBefore) {
            openGap(HistoryGap(edgeTime = newest, tailTime = oldestBefore))
        }
        return oldest..newest
    }

    /**
     * One page, taken from the newer side. The original fills from the older edge, which
     * puts each page on the far side of the separator; filling from the tail instead puts
     * it in front of a reader scrolling back through history, which is the way a hole is
     * usually met, and makes this the same backward paging as the rest of the history.
     */
    fun fillGap(gap: HistoryGap) {
        if (fillingGap || gap !in gaps) return
        fillingGap = true
        viewModelScope.launch {
            try {
                val known = messageDao.count(myId, chatId)
                val rows = history.page(
                    chatId,
                    from = gap.tailTime,
                    backward = GAP_PAGE,
                    forward = 0,
                )
                if (rows == null) return@launch
                store(rows)
                resolveSenders(rows)
                val added = messageDao.count(myId, chatId) - known
                window.value += added
                val oldest = rows?.minOfOrNull { it.resolvedTime }
                replaceGap(
                    gap,
                    if (added == 0 || oldest == null || oldest >= gap.tailTime) {
                        gap.copy(tailTime = gap.edgeTime)
                    } else {
                        gap.copy(tailTime = oldest)
                    },
                )
            } finally {
                fillingGap = false
            }
        }
    }

    private fun openGap(gap: HistoryGap) {
        if (gap.closed) return
        updateGaps(gaps.filterNot { it.edgeTime == gap.edgeTime } + gap)
    }

    private fun replaceGap(gap: HistoryGap, next: HistoryGap) {
        updateGaps(gaps.map { if (it == gap) next else it })
    }

    private fun updateGaps(next: List<HistoryGap>) {
        gaps = next.filterNot { it.closed }.sortedBy { it.edgeTime }
        viewModelScope.launch { account.historyGaps.save(chatId, gaps) }
    }

    private fun flash(messageId: String) {
        flashJob?.cancel()
        highlighted = messageId
        flashJob = viewModelScope.launch {
            delay(HIGHLIGHT_MILLIS)
            if (highlighted == messageId) highlighted = null
        }
    }

    fun onComposerChanged(value: TextFieldValue) {
        val previous: String
        synchronized(composerLock) {
            composerClaimed = true
            previous = composer.text
            composer = value
        }
        mentions.update(mentionsEnabled, value)
        if (value.text == previous) return
        formatting.remap(previous, value.text)
        formattingRevision++
        account.drafts.save(chatId, value.text)
        if (value.text.isNotEmpty()) notifyTyping(force = previous.isEmpty())
    }

    /**
     * The server holds a scheduled message until its time, so it does not go through the
     * outbox: there is nothing local to deliver, and a retry would double it.
     */
    /** Not while an edit is being written: the edit would outlive it and take the next send. */
    fun schedule(timeToFire: Long, onResult: (Boolean) -> Unit) {
        if (editing != null) return
        val typed = composer.text
        val text = typed.trim()
        if (text.isEmpty()) return
        formatting.remap(typed, text)
        val elements = outgoingElements()
        val encrypted = crypto.isEnabled(chatId)
        viewModelScope.launch {
            val wire = if (encrypted) outgoing(text, formatting.ranges()) else text
            if (wire == null) return@launch
            val done = account.scheduled.schedule(chatId, wire, timeToFire, elements)
            if (done) {
                setComposerText("")
                account.drafts.clear(chatId)
                hasScheduled = true
            }
            onResult(done)
        }
    }

    /** Turns the header button on the moment something is scheduled, before any refresh. */
    var hasScheduled by mutableStateOf(false)
        private set

    fun toggleFormat(format: TextFormat) {
        val selection = composer.selection
        formatting.toggle(format, selection.min, selection.max)
        formattingRevision++
    }

    fun isFormatActive(format: TextFormat): Boolean {
        val selection = composer.selection
        return formatting.isActive(format, selection.min, selection.max)
    }

    /**
     * Puts the picked name where the `@word` was typed and pins the mention to it. The text
     * change is remapped first, exactly as a keystroke would be, so everything else on the
     * line keeps its formatting.
     */
    fun insertMention(member: ChatMember) {
        val query = mentions.query ?: return
        val text = composer.text
        if (query.end > text.length || member.name.isEmpty()) return
        val inserted = "${member.name} "
        val next = text.replaceRange(query.start, query.end, inserted)
        formatting.remap(text, next)
        formatting.addMention(query.start, query.start + member.name.length, member.id)
        formattingRevision++
        composer = TextFieldValue(next, TextRange(query.start + inserted.length))
        account.drafts.save(chatId, next)
        mentions.update(mentionsEnabled, composer)
    }

    /**
     * An animoji picked in the panel goes in at the cursor, replacing any selection — the emoji
     * itself in the text and its animation as an ANIMOJI range, the original's `insertAnimoji`.
     * Deviation: the field shows the emoji as the font draws it, since a text field takes no
     * inline content; the sent message shows the animation.
     */
    fun insertAnimoji(animoji: Animoji) {
        val lottieUrl = animoji.lottieUrl ?: animoji.playUrl ?: return
        val previous: String
        val next: String
        val start: Int
        synchronized(composerLock) {
            composerClaimed = true
            previous = composer.text
            start = composer.selection.min.coerceIn(0, previous.length)
            next = previous.replaceRange(start, composer.selection.max.coerceIn(0, previous.length), animoji.emoji)
            composer = TextFieldValue(next, TextRange(start + animoji.emoji.length))
        }
        formatting.remap(previous, next)
        formatting.addAnimoji(start, start + animoji.emoji.length, animoji.id, lottieUrl)
        formattingRevision++
        account.drafts.save(chatId, next)
        mentions.update(mentionsEnabled, composer)
        if (previous.isEmpty()) notifyTyping(force = true)
    }

    /** Text another app shared, left in the composer for the user to send. */
    fun offerText(text: String) {
        setComposerText(text)
    }

    /** Text set from anywhere but the keyboard: a draft restored, an edit started, a send done. */
    private fun setComposerText(text: String, ranges: List<FormatRange> = emptyList()) {
        formatting.load(ranges)
        formattingRevision++
        composer = TextFieldValue(text, TextRange(text.length))
        mentions.hide()
    }

    /** Repeated while typing continues, well inside the deadline the peer applies. */
    private fun notifyTyping(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastTypingSentAt < TYPING_INTERVAL_MILLIS) return
        lastTypingSentAt = now
        account.activity.notifyActivity(chatId)
    }

    val peerActivity: StateFlow<ChatActivity?> = account.activity.activities
        .map { it[chatId] }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun send() {
        val typed = composer.text
        if (typed.isBlank()) return
        /** Trimming moves every offset, so the ranges are carried across it like any edit. */
        val text = typed.trim()
        formatting.remap(typed, text)
        val edited = editing
        val ranges = formatting.ranges()
        val elements = outgoingElements()
        setComposerText("")
        account.drafts.clear(chatId)
        if (edited != null) {
            editing = null
            viewModelScope.launch {
                val wire = outgoing(text, ranges)
                if (wire == null) {
                    editing = edited
                    return@launch
                }
                val error = account.messageActions.edit(chatId, edited.id, wire, elements)
                if (error != null) {
                    editing = edited
                    restoreComposer(text, ranges)
                    editFailure = error
                    return@launch
                }
                restoreBeforeEditing()
            }
            return
        }
        if (text.isBlank()) return
        val replyId = replyTo?.id?.toLongOrNull()
        replyTo = null
        if (!crypto.isEnabled(chatId)) {
            sentFlightId = outbox.enqueue(chatId, text, replyId, elements)?.let { "$PENDING_PREFIX$it" }
            return
        }
        viewModelScope.launch {
            val wire = outgoing(text, ranges) ?: return@launch
            sentFlightId = outbox.enqueue(chatId, wire, replyId, elements)?.let { "$PENDING_PREFIX$it" }
        }
    }

    /**
     * What the sheet or the file picker hands over goes out at once, as it does in the
     * original, split into messages the way the original splits it. A reply being written
     * attaches to the first of them.
     *
     * An encrypted chat sends photos sealed — a noise PNG under the password, a `.kce` file whose
     * ticket rides in the session under end-to-end — and refuses the rest: putting it on the
     * server in the clear under a lock is worse than not sending it.
     */
    fun sendAttachments(context: Context, attachments: List<PendingAttachment>, caption: String): Boolean {
        if (attachments.isEmpty()) return true
        if (crypto.isEnabled(chatId)) {
            sendEncrypted(context.applicationContext, attachments, caption)
            return true
        }
        var replyId = replyTo?.id?.toLongOrNull()
        replyTo = null
        AttachmentBatches.split(attachments, caption).forEach { batch ->
            outbox.enqueue(chatId, batch.caption, replyId, emptyList(), batch.attachments)
            replyId = null
        }
        return true
    }

    /**
     * The original's `sendEncryptedPhotos`: each photo sealed into a noise PNG and sent as a file
     * of its own, then the caption as an encrypted message after them. Videos and documents
     * cannot be encrypted (nor in the original) and are refused with its words; a photo that
     * fails stops the rest, so nothing goes out in an order the sender did not see.
     */
    private fun sendEncrypted(context: Context, attachments: List<PendingAttachment>, caption: String) {
        val e2ee = crypto.e2ee.isActive(chatId)
        val photos = attachments.filter { it.kind == PendingAttachmentKind.PHOTO }
        val refused = attachments - photos.toSet()
        PickedMediaStore.release(refused)
        when {
            refused.any { it.kind == PendingAttachmentKind.VIDEO } -> encryptionFailure = EncryptionFailure.VideoRefused
            refused.isNotEmpty() -> encryptionFailure = EncryptionFailure.FileRefused
        }
        if (photos.isEmpty()) return
        var replyId = replyTo?.id?.toLongOrNull()
        replyTo = null
        account.scope.launch {
            for ((index, photo) in photos.withIndex()) {
                var failure: EncryptionFailure? = null
                if (e2ee) {
                    var wire: String? = null
                    val sealed = PickedMediaStore.sealPhoto(context, photo, E2eePhoto.EXTENSION) { png ->
                        val prepared = withContext(Dispatchers.Default) {
                            runCatching { E2eePhoto.seal(png, "photo_${System.currentTimeMillis() * 1000}.png") }.getOrNull()
                        } ?: return@sealPhoto null
                        when (val text = crypto.e2ee.encryptTicket(chatId, prepared.ticket)) {
                            is E2eeEncryption.Text -> prepared.file.also { wire = text.wire }
                            else -> null
                        }
                    }
                    val text = wire
                    if (sealed == null || text == null) {
                        sealed?.let { PickedMediaStore.release(listOf(it)) }
                        PickedMediaStore.release(photos.drop(index))
                        withContext(Dispatchers.Main) { encryptionFailure = EncryptionFailure.PhotoFailed }
                        return@launch
                    }
                    outbox.enqueue(chatId, text, replyId, emptyList(), listOf(sealed))
                    replyId = null
                    continue
                }
                val sealed = PickedMediaStore.sealPhoto(context, photo) { png ->
                    when (val result = crypto.encryptImage(chatId, png)) {
                        is ImageEncryption.Sealed -> result.noisePng
                        ImageEncryption.NoKey -> null.also { failure = EncryptionFailure.PhotoNoKey }
                        ImageEncryption.Failed -> null.also { failure = EncryptionFailure.PhotoFailed }
                    }
                }
                if (sealed == null) {
                    PickedMediaStore.release(photos.drop(index))
                    withContext(Dispatchers.Main) { encryptionFailure = failure ?: EncryptionFailure.PhotoFailed }
                    return@launch
                }
                outbox.enqueue(chatId, "", replyId, emptyList(), listOf(sealed))
                replyId = null
            }
            if (caption.isBlank()) return@launch
            when (val text = crypto.encrypt(chatId, caption)) {
                is Encryption.Text -> if (text.value.length <= MAX_ENCRYPTED_MESSAGE_LENGTH) {
                    outbox.enqueue(chatId, text.value)
                } else {
                    withContext(Dispatchers.Main) { encryptionFailure = EncryptionFailure.TooLong }
                }
                Encryption.NoKey -> withContext(Dispatchers.Main) { encryptionFailure = EncryptionFailure.NoKey }
                Encryption.TooLong -> withContext(Dispatchers.Main) { encryptionFailure = EncryptionFailure.TooLong }
                Encryption.AwaitingPeer -> withContext(Dispatchers.Main) { encryptionFailure = EncryptionFailure.AwaitingPeer }
                Encryption.Failed -> withContext(Dispatchers.Main) { encryptionFailure = EncryptionFailure.Failed }
            }
        }
    }

    /**
     * A finished recording goes out as a message of its own, as the original sends it: no
     * caption and no reply — the reply being written stays for the next text. The original
     * has no voice encryption at all, so an encrypted chat sends it as it is, like there.
     */
    fun sendVoice(recording: File, durationMs: Long, levels: List<Float>) {
        val voice = PendingAttachment(
            kind = PendingAttachmentKind.VOICE,
            uri = Uri.fromFile(recording).toString(),
            name = recording.name,
            size = recording.length(),
            durationMs = durationMs,
            wave = VoiceWave.bars(levels),
        )
        outbox.enqueue(chatId, "", attachments = listOf(voice))
    }

    /**
     * A sticker goes out alone, by its id, as the original's `sendStickerMessage`: no caption
     * and no reply. The original has no sticker encryption either — it is the server's picture.
     */
    fun sendSticker(sticker: Sticker) {
        outbox.enqueue(
            chatId,
            "",
            attachments = listOf(
                PendingAttachment(
                    kind = PendingAttachmentKind.STICKER,
                    uri = sticker.url,
                    name = sticker.id.toString(),
                    width = sticker.width ?: 0,
                    height = sticker.height ?: 0,
                    stickerId = sticker.id,
                    lottieUrl = sticker.lottieUrl,
                ),
            ),
        )
    }

    /**
     * A poll, a point or a person goes out alone, as the original's `sendPollMessage`,
     * `sendLocationMessage` and `sendContactMessage` send them: no caption, and the reply being
     * written stays. None of them can be encrypted (the original refuses them too), so an
     * encrypted chat answers false and nothing leaves.
     */
    fun sendPoll(draft: PollDraft): Boolean = sendNamed(
        PendingAttachment(
            kind = PendingAttachmentKind.POLL,
            uri = "",
            name = draft.title,
            pollAnswers = draft.answers,
            pollSettings = draft.settings,
        ),
    )

    fun sendLocation(latitude: Double, longitude: Double): Boolean = sendNamed(
        PendingAttachment(
            kind = PendingAttachmentKind.LOCATION,
            uri = "",
            name = "",
            latitude = latitude,
            longitude = longitude,
            zoom = LOCATION_ZOOM,
        ),
    )

    fun sendContact(contact: ContactEntry): Boolean = sendNamed(
        PendingAttachment(
            kind = PendingAttachmentKind.CONTACT,
            uri = contact.avatarUrl.orEmpty(),
            name = contact.name,
            contactId = contact.id,
        ),
    )

    val encrypted: Boolean get() = crypto.isEnabled(chatId)

    /** A bot's MESSAGE button: its label goes to the chat as a message of one's own; not into an encrypted chat. */
    fun sendButtonText(text: String): Boolean {
        if (crypto.isEnabled(chatId)) return false
        outbox.enqueue(chatId, text)
        return true
    }

    private fun sendNamed(attachment: PendingAttachment): Boolean {
        if (crypto.isEnabled(chatId)) return false
        outbox.enqueue(chatId, "", attachments = listOf(attachment))
        return true
    }

    /** A round note goes out alone, as the voice does: no caption, and the reply stays. */
    fun sendVideoNote(note: PendingAttachment) {
        outbox.enqueue(chatId, "", attachments = listOf(note))
    }

    /**
     * Ranges describe the plaintext, and an encrypted chat sends ciphertext instead, so the
     * formatting cannot travel with it — it would style the wrong characters on the far side.
     */
    private fun outgoingElements(): List<MessageElementPayload> =
        if (crypto.isEnabled(chatId)) emptyList() else formatElements(formatting.ranges())

    /**
     * What actually goes on the wire. Null means the text must not leave the device;
     * [encryptionFailure] says why and the composer keeps what was typed.
     *
     * Deviation from the original: it encrypts new messages but sends an edit in the clear,
     * which would put the plaintext of an encrypted message on the server.
     */
    private suspend fun outgoing(text: String, ranges: List<FormatRange>): String? {
        if (!crypto.isEnabled(chatId)) return text
        when (val sealed = crypto.encrypt(chatId, text)) {
            is Encryption.Text -> {
                if (sealed.value.length <= MAX_ENCRYPTED_MESSAGE_LENGTH) return sealed.value
                encryptionFailure = EncryptionFailure.TooLong
            }
            Encryption.NoKey -> encryptionFailure = EncryptionFailure.NoKey
            Encryption.TooLong -> encryptionFailure = EncryptionFailure.TooLong
            Encryption.AwaitingPeer -> encryptionFailure = EncryptionFailure.AwaitingPeer
            Encryption.Failed -> encryptionFailure = EncryptionFailure.Failed
        }
        restoreComposer(text, ranges)
        return null
    }

    /** Encryption refused the message, so what was typed goes back exactly as it was. */
    private fun restoreComposer(text: String, ranges: List<FormatRange>) {
        setComposerText(text, ranges)
        account.drafts.save(chatId, text)
    }

    /**
     * Set when an edit was refused or could not be sent (offline): the typed text and the edit
     * are put back, as a failed send's are, and the screen says why — they used to be lost.
     */
    var editFailure by mutableStateOf<ApiError?>(null)
        private set

    fun editFailureReported() {
        editFailure = null
    }

    /** Set when a message could not be encrypted; the screen reports it and clears it. */
    var encryptionFailure by mutableStateOf<EncryptionFailure?>(null)
        private set

    fun encryptionFailureReported() {
        encryptionFailure = null
    }

    /**
     * Who read it makes sense only in a group: a dialog has one reader and the ticks
     * already say it. A control message and one still being sent have nothing to ask about.
     */
    fun canShowReadBy(message: ChatMessage): Boolean =
        isGroup && !message.isControl && message.id.toLongOrNull() != null

    private val isGroup: Boolean get() = meta?.type == "CHAT" || meta?.type == "GROUP"

    /** Groups only, and only for those the chat lets pin; a pending message has no id yet. */
    fun canPin(message: ChatMessage): Boolean =
        meta?.canPin == true && !message.isControl && message.id.toLongOrNull() != null

    suspend fun togglePin(message: ChatMessage): PinResult {
        val id = message.id.toLongOrNull() ?: return PinResult.Failed
        val unpinning = meta?.pinned?.id == id
        val done = account.chats.setPinnedMessage(chatId, if (unpinning) null else id)
        return when {
            !done -> PinResult.Failed
            unpinning -> PinResult.Unpinned
            else -> PinResult.Pinned
        }
    }

    suspend fun unpin(): PinResult =
        if (account.chats.setPinnedMessage(chatId, null)) PinResult.Unpinned else PinResult.Failed

    fun startReply(message: ChatMessage) {
        if (editing != null) cancelEditing()
        replyTo = message
    }

    fun cancelReply() {
        replyTo = null
    }

    /**
     * What was being written when an edit began; it comes back when the edit ends. An edit used
     * to take the composer for good — the unsent text was lost, and a reply started meanwhile
     * sent the edited text as a new message.
     */
    private var beforeEditing: Pair<String, List<FormatRange>>? = null

    fun startEditing(message: ChatMessage) {
        replyTo = null
        if (editing == null) beforeEditing = composer.text to formatting.ranges()
        editing = message
        setComposerText(message.text, message.formats)
    }

    fun cancelEditing() {
        editing = null
        restoreBeforeEditing()
    }

    private fun restoreBeforeEditing() {
        val (text, ranges) = beforeEditing ?: ("" to emptyList())
        beforeEditing = null
        if (editing != null || composer.text.isNotEmpty()) return
        setComposerText(text, ranges)
        if (text.isBlank()) account.drafts.clear(chatId) else account.drafts.save(chatId, text)
    }

    fun canEdit(message: ChatMessage): Boolean =
        message.senderId == myId && !message.sending && !message.failed &&
            !message.isControl && message.media.isEmpty() && message.text.isNotEmpty()

    fun toggleSelection(message: ChatMessage) {
        selected = if (message.id in selected) selected - message.id else selected + message.id
    }

    fun clearSelection() {
        selected = emptySet()
    }

    fun selectOnly(messages: List<ChatMessage>) {
        selected = messages.mapTo(LinkedHashSet()) { it.id }
    }

    fun selectedMessages(): List<ChatMessage> = messages.filter { it.id in selected }

    fun deleteSelected(forEveryone: Boolean) {
        val ids = selectedMessages().filterNot { it.sending || it.failed }.map { it.id }
        val pending = selectedMessages().filter { it.sending || it.failed }
        clearSelection()
        pending.forEach(::discard)
        if (ids.isEmpty()) return
        viewModelScope.launch { account.messageActions.delete(chatId, ids, forEveryone) }
    }

    fun retry(message: ChatMessage) {
        pendingCid(message)?.let(outbox::retry)
    }

    fun discard(message: ChatMessage) {
        pendingCid(message)?.let(outbox::discard)
    }

    /** Stops a send whose files are still going up; false once it is past that point. */
    fun cancelSend(message: ChatMessage): Boolean =
        pendingCid(message)?.let(outbox::cancel) ?: false

    private fun pendingCid(message: ChatMessage): Long? = message.id
        .takeIf { it.startsWith(PENDING_PREFIX) }
        ?.removePrefix(PENDING_PREFIX)
        ?.toLongOrNull()

    /** VIDEO_PLAY (83), highest quality first; empty on failure. */
    suspend fun videoSources(messageId: String, media: MediaAttach): LinkedHashMap<String, String> =
        VideoSources.fetch(chatId, messageId, media.videoId, media.videoToken)

    /** Room replaces on (accountId, id), so history, pushes and echoes cannot duplicate. */
    private suspend fun store(rows: List<ContentMessagePayload>) = withContext(Dispatchers.Default) {
        val entities = rows.mapNotNull { ChatEntityMapper.toMessageEntity(it, myId, chatId) }
        if (entities.isNotEmpty()) messageDao.upsert(entities)
    }

    private suspend fun subscribePushes() {
        Api.pushes.collect { push ->
            surviving("chat push") {
                when (push) {
                    is ServerPush.Message -> onNotifMessage(push)
                    is ServerPush.Mark -> onNotifMark(push)
                    is ServerPush.Presence -> onNotifPresence(push)
                    is ServerPush.MessagesDeleted -> onNotifDelete(push)
                    is ServerPush.ReactionsChanged -> onNotifReactions(push)
                    else -> Unit
                }
            }
        }
    }

    private suspend fun onNotifMessage(push: ServerPush.Message) {
        if (push.chatId != chatId) return
        val message = push.message
        val id = message.resolvedId ?: return
        when (message.status) {
            "REMOVED" -> {
                messageDao.markDeleted(myId, listOf(id))
                account.chats.messagesDeleted(chatId, listOf(id))
            }
            else -> {
                store(listOf(message))
                resolveSenders(listOf(message))
                if (message.status == "EDITED") account.chats.messageEdited(chatId, message)
                if (message.status != "EDITED") {
                    val unseen = !AppVisibility.visible.value && account.chats.openChatId == chatId &&
                        message.resolvedSender != myId
                    account.chats.applyIncomingMessage(chatId, message, incrementUnread = unseen)
                    markRead()
                }
            }
        }
    }

    private fun onNotifMark(push: ServerPush.Mark) {
        if (push.chatId != chatId) return
        val userId = push.userId
        val mark = push.mark
        if (userId == 0L || userId == myId || mark == 0L) return
        if (push.setAsUnread) return
        if (mark > otherReadTime) otherReadTime = mark
        account.chats.updateReadMark(chatId, userId, mark)
    }

    private fun onNotifPresence(push: ServerPush.Presence) {
        account.contacts.rememberPresence(push.userId, push.status, push.seen)
        val otherId = meta?.otherId ?: return
        if (push.userId != otherId) return
        otherPresenceStatus = push.status
        otherPresenceSeen = push.seen
    }

    private suspend fun onNotifReactions(push: ServerPush.ReactionsChanged) {
        if (push.chatId != chatId) return
        account.messageActions.storeReactions(chatId, push.messageId, push.info, push.ownKnown)
    }

    /**
     * Who saw the message, with the reaction each of them left. Read marks come from the
     * stored participants, the reactions from MSG_DETAILED_REACTIONS.
     */
    suspend fun readers(message: ChatMessage): List<MessageReader> {
        val reactions = account.messageActions.detailedReactions(chatId, message.id)
        val participants = account.database.chats().participants(myId, chatId)
        val ids = LinkedHashSet<Long>()
        participants
            .filter { it.participantId != myId && it.readMark >= message.time && message.time > 0 }
            .forEach { ids.add(it.participantId) }
        ids.addAll(reactions.keys.filter { it != myId })
        if (ids.isNotEmpty()) account.contacts.resolve(ids)
        return ids.map { id ->
            val ref = account.contacts.get(id)
            MessageReader(
                id = id,
                name = ref?.name,
                avatarUrl = ref?.avatarUrl,
                reaction = reactions[id],
            )
        }
    }

    /** Tapping the reaction already set removes it, as everywhere else. */
    /** The original's `_reactionAllowed`: taking one's own reaction back is always allowed. */
    fun reactionAllowed(message: ChatMessage, emoji: String): Boolean {
        val settings = reactionSettings ?: return true
        val mine = message.yourReaction
        if (mine != null && ChatReactionSettings.normalize(mine) == ChatReactionSettings.normalize(emoji)) return true
        return settings.allowsOn(emoji, ChatReactionSettings.presentWithoutMine(message.reactions.map { it.emoji to it.count }, mine))
    }

    /**
     * The original's `_offeredQuickReactions`: the quick row keeps its order but drops what the
     * chat refuses, topped up from the rest of [all] so it stays as long; nothing when reactions
     * are off.
     */
    fun offeredReactions(message: ChatMessage, quick: List<String>, all: List<String>): Pair<List<String>, List<String>> {
        if (reactionSettings?.isActive == false) return emptyList<String>() to emptyList()
        val allowed = all.filter { reactionAllowed(message, it) }
        val offered = quick.filter { reactionAllowed(message, it) }.toMutableList()
        for (emoji in allowed) {
            if (offered.size >= quick.size) break
            if (emoji !in offered) offered.add(emoji)
        }
        return offered to allowed
    }

    /** False when the chat does not take [emoji] on this message; nothing is sent then. */
    fun toggleReaction(message: ChatMessage, emoji: String): Boolean {
        if (!reactionAllowed(message, emoji)) return false
        val mine = message.yourReaction
        if (mine != null && ChatReactionSettings.normalize(mine) == ChatReactionSettings.normalize(emoji)) {
            account.messageActions.cancelReaction(chatId, message.id)
        } else {
            account.messageActions.react(chatId, message.id, emoji)
        }
        return true
    }

    private suspend fun onNotifDelete(push: ServerPush.MessagesDeleted) {
        if (push.chatId != chatId) return
        if (push.messageIds.isNotEmpty()) messageDao.markDeletedAll(myId, push.messageIds)
    }

    private suspend fun loadPeerCard(peer: Long) {
        if (preview || chatId == 0L || peer in account.contacts.savedContactIds) return
        try {
            if (account.contacts.knownBot(peer) == true) return
            val contact = account.contacts.profiles(listOf(peer)).firstOrNull { it.resolvedId == peer } ?: return
            if ("BOT" in contact.options || peer in account.contacts.savedContactIds) return
            peerCard = PeerCard.of(contact)
            if (!account.chatActions.nonContactBarHidden(chatId)) {
                stranger = parseContactProfiles(listOf(contact))[peer]?.takeUnless { it.bot || it.deleted }
            }
            viewModelScope.launch {
                account.contacts.savedIds.first { peer in it }
                stranger = null
                peerCard = null
            }
            val count = account.chats.commonGroups(peer).groups.size
            if (count > 0 && peer !in account.contacts.savedContactIds) peerCard = PeerCard.of(contact, count)
        } catch (failure: ApiException) {
            return
        }
    }

    private suspend fun fetchPresence(otherId: Long) {
        val presence = account.contacts.fetchPresence(otherId) ?: return
        otherPresenceStatus = presence.resolvedStatus
        otherPresenceSeen = presence.resolvedSeen
    }

    /** A chat shown in the list's preview card: read without being marked as read. */
    var preview = false

    /**
     * Read up to the newest stored message — taken from the store, not from [messages]: that
     * state follows Room a moment later, so right after storing a page or a push it still named
     * the message before, and the mark the server got was one short (or none on an empty chat).
     */
    /**
     * Read only by someone who sees it: the app in front and this chat the one on top. An open
     * chat left under Home, the screen off or another screen used to mark every message that
     * came in as read — the sender saw "read", and the notification was for a read message.
     * What is owed is marked by [catchUpReading] once the chat is seen again.
     */
    private var readOwed = false

    fun catchUpReading() {
        if (readOwed) markRead()
    }

    private fun markRead() {
        if (preview) return
        if (!AppVisibility.visible.value || account.chats.openChatId != chatId) {
            readOwed = true
            return
        }
        readOwed = false
        viewModelScope.launch {
            val last = messageDao.latest(myId, chatId, 1).firstOrNull() ?: return@launch
            val messageId = last.id.toLongOrNull() ?: return@launch
            account.chats.markChatReadLocal(chatId, last.time)
            surviving("send read mark") { account.chats.sendReadMark(chatId, messageId, last.time) }
        }
    }

    private suspend fun resolveSenders(rows: List<ContentMessagePayload>) {
        if (meta?.type == "DIALOG") return
        val senders = rows.mapNotNullTo(HashSet()) { row ->
            row.resolvedSender.takeIf { it != 0L && it != myId }
        }
        if (senders.isNotEmpty()) account.contacts.resolve(senders)
    }

    private var started = false
    private var lastTypingSentAt = 0L
    private var flashJob: Job? = null

    /** Written and read only by the flow that maps stored rows, which runs serially. */
    private var parsed = emptyMap<String, Pair<String, ChatMessage>>()
    private var parsedRevision: Any? = null
    private var fillingGap = false

    companion object {
        const val PENDING_PREFIX = "temp_"
        private val PENDING_MEDIA_KINDS = setOf(
            PendingAttachmentKind.PHOTO,
            PendingAttachmentKind.VIDEO,
            PendingAttachmentKind.VIDEO_NOTE,
        )
        private const val INITIAL_PAGE = 50
        private const val LOCATION_ZOOM = 15.0
        private const val PAGE = 30
        private const val DAY_MILLIS = 86_400_000L
        private const val TYPING_INTERVAL_MILLIS = 4_000L
        private const val WALK_PAGES = 10
        private const val JUMP_WINDOW_BEFORE = 40
        private const val JUMP_WINDOW_AFTER = 20
        private const val GAP_PAGE = 60
        private const val HIGHLIGHT_MILLIS = 1_400L
    }
}
