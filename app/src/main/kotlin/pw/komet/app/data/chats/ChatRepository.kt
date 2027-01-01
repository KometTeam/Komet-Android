package pw.komet.app.data.chats

import pw.komet.app.backend.protocol.longValue
import kotlinx.serialization.json.JsonNull
import pw.komet.app.data.sync.configSection
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.flow.update
import pw.komet.app.core.database.markDeletedAll
import pw.komet.app.core.coroutines.surviving
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import pw.komet.app.backend.Api
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.protocol.ChatConfigPayload
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.protocol.ChatInfoPayload
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ChatsListResponse
import pw.komet.app.backend.protocol.ContactPresencePayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.LoginConfigPayload
import pw.komet.app.backend.protocol.LoginResponse
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.protocol.jsonNumber
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.core.database.ChatEntity
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put
import pw.komet.app.data.contacts.ContactRepository

/**
 * Room is the source of the chat list; the network only writes into it. Rows carry the
 * raw payload, so [decoded] memoises the parse per row and re-runs it only when a row
 * actually changed. [observePushes] runs once per account, so a reconnect never stacks
 * up collectors.
 */
class ChatRepository(
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val contacts: ContactRepository,
    private val database: KometDatabase,
    private val source: ChatSource,
    private val readMarks: ReadMarkSource,
    private val outbox: () -> OutboxRepository? = { null },
) {
    /** Sends the read mark only; the stored row is marked by [markChatReadLocal]. Throws on failure. */
    /** CHAT_INFO for the chat's profile; throws on failure. */
    suspend fun chatInfo(chatId: Long): ChatInfoPayload? {
        val before = payloadOf(chatId)
        val info = source.info(chatId)?.takeIf { it.resolvedId == chatId } ?: return null
        val stored = payloadOf(chatId)
        if (info.type == "DIALOG" && before != null &&
            (info.isSuspended != null && info.isSuspended != before.isSuspended ||
                info.restrictions != null && info.restrictions != before.restrictions)
        ) {
            writeMutex.withLock {
                applyToChat(chatId) { chat ->
                    chat.copy(
                        isSuspended = info.isSuspended?.takeIf { chat.isSuspended == before.isSuspended } ?: chat.isSuspended,
                        restrictions = info.restrictions?.takeIf { chat.restrictions == before.restrictions } ?: chat.restrictions,
                    )
                }
            }
        } else if (info.type != "DIALOG" && info.resolvedOwner > 0L &&
            (stored?.type.isNullOrBlank() || stored.resolvedOwner <= 0L)
        ) {
            writeMutex.withLock {
                applyToChat(chatId) { it.withMissingIdentity(info.type, info.resolvedOwner) }
            }
        }
        return info
    }

    internal suspend fun activeChannel(chatId: Long): ChatPayload? = try {
        source.chat(chatId)?.takeIf { it.resolvedIdOrNull == chatId && it.type == "CHANNEL" && it.status == "ACTIVE" }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    suspend fun commonGroups(peerId: Long, marker: String? = null): CommonGroupsPage =
        source.commonGroups(peerId, marker)

    suspend fun sendReadMark(chatId: Long, messageId: Long, time: Long) = readMarks.markRead(chatId, messageId, time)

    private val dao = database.chats()

    private val _folderPayloads = MutableStateFlow<List<ChatFolderPayload>>(emptyList())
    private val _folderOrder = MutableStateFlow<List<String>>(emptyList())
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded

    private val decoded = HashMap<Long, Pair<String, ChatPayload>>()
    private val snapshot = MutableStateFlow<Map<Long, ChatPayload>>(emptyMap())
    private val transientChats = LinkedHashMap<Long, ChatPayload>()

    private val writeMutex = Mutex()
    private val pinVisibilityMutex = Mutex()
    private var paginationJob: Job? = null
    internal val historyHeads = MutableStateFlow<Map<Long, HistoryHead>>(emptyMap())
    private var membership: Map<String, Set<Long>?> = emptyMap()
    private var presence: Map<String, ContactPresencePayload> = emptyMap()

    /** Skipped here: the open chat's own controller handles its pushes. */
    @Volatile
    var openChatId: Long? = null

    /**
     * Chats a delete or a leave is waiting on: gone from the list at once, while the undo
     * notification still lets them come back; the request goes out only once it expires.
     */
    private val held = MutableStateFlow<Set<Long>>(emptySet())

    private val parsed: StateFlow<List<ParsedChat>> = combine(
        dao.observeChats(accountId),
        contacts.revision,
    ) { rows, _ -> parseRows(rows) }
        .combine(held) { rows, hidden -> if (hidden.isEmpty()) rows else rows.filterNot { it.id in hidden } }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val archivedPayloads = MutableStateFlow<Map<Long, ChatPayload>>(emptyMap())

    /**
     * Kept apart from [chats]: the archive is small and not in any folder. It is the server's
     * hidden folder [ARCHIVE_FOLDER_ID], mirrored into the rows' `archived` flag once the
     * device's own archive from before has been moved there ([archiveMovedToServer]).
     */
    val archivedChats: StateFlow<List<ChatPreview>> = combine(
        dao.observeArchived(accountId),
        contacts.revision,
    ) { rows, _ ->
        val payloads = LinkedHashMap<Long, ChatPayload>()
        val config = HashMap<String, ChatConfigPayload>()
        val out = ArrayList<ParsedChat>()
        rows.forEach { row ->
            val payload = ChatEntityMapper.toPayload(row)
            payloads[row.id] = payload
            config[row.id.toString()] = row.config()
            ChatListParser.parse(payload, accountId, config, presence, contacts::get)?.let(out::add)
        }
        archivedPayloads.value = payloads
        ChatListParser.order(out).map { it.preview }
    }
        .combine(held) { rows, hidden -> if (hidden.isEmpty()) rows else rows.filterNot { it.id in hidden } }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** A chat this account has just created: in the list at once, before any push names it. */
    suspend fun storeCreated(chat: ChatPayload) {
        writeMutex.withLock { store(listOf(chat), config = null) }
    }

    internal suspend fun storeNewChat(chat: ChatPayload, kind: ChatCreationRepository.Kind) {
        val owner = if (chat.resolvedOwner > 0L) chat.owner else JsonPrimitive(accountId)
        storeCreated(chat.copy(type = kind.wire, owner = owner))
    }

    private fun ChatPayload.withMissingIdentity(knownType: String?, knownOwner: Long): ChatPayload {
        val kind = type?.takeIf { it.isNotBlank() } ?: knownType
        val fillOwner = resolvedOwner <= 0L && knownOwner > 0L && kind != "DIALOG" && (knownType == null || kind == knownType)
        return copy(type = kind, owner = if (fillOwner) JsonPrimitive(knownOwner) else owner)
    }

    @Volatile
    var archiveOnServer = false
        private set

    private val pendingArchive = MutableStateFlow<Map<Long, Boolean>>(emptyMap())

    /** The archive as the server holds it, with the changes still on their way; null before the move. */
    private fun serverArchive(folders: List<ChatFolderPayload> = _folderPayloads.value): Set<Long>? {
        if (!archiveOnServer) return null
        val ids = folders.firstOrNull { it.resolvedId == ARCHIVE_FOLDER_ID }?.includedChatIds().orEmpty().toMutableSet()
        pendingArchive.value.forEach { (id, archived) -> if (archived) ids += id else ids -= id }
        return ids
    }

    private suspend fun applyArchive(folders: List<ChatFolderPayload> = _folderPayloads.value) {
        val ids = serverArchive(folders) ?: return
        writeMutex.withLock { dao.setArchiveMembership(accountId, ids.toList()) }
    }

    private suspend fun applyFolderState(folders: List<ChatFolderPayload>) {
        applyFavorites(folders)
        applyArchive(folders)
    }

    /** The device's archive from before the server kept one; empty once it has been moved. */
    suspend fun localArchivedIds(): List<Long> = dao.archivedIds(accountId)

    suspend fun archiveMovedToServer() {
        database.syncState().put(accountId, SyncKeys.ARCHIVE_ON_SERVER, "1")
        archiveOnServer = true
        applyArchive()
    }

    /** Shown at once, before the server's answer; [settleArchive] drops it again. */
    suspend fun expectArchive(chatIds: Collection<Long>, archived: Boolean) {
        pendingArchive.update { it + chatIds.associateWith { archived } }
        applyArchive()
    }

    suspend fun settleArchive(chatIds: Collection<Long>) {
        pendingArchive.update { it - chatIds.toSet() }
        applyArchive()
    }

    fun hold(ids: Collection<Long>) {
        held.update { it + ids }
    }

    fun release(ids: Collection<Long>) {
        held.update { it - ids.toSet() }
    }

    fun preview(chatId: Long): ChatPreview? =
        chats.value.firstOrNull { it.id == chatId } ?: archivedChats.value.firstOrNull { it.id == chatId }

    fun folderPayloads(): List<ChatFolderPayload> = _folderPayloads.value

    fun folderOrder(): List<String> = _folderOrder.value

    suspend fun removeFolders(ids: Collection<String>) {
        val removed = ids.toSet()
        val folders = _folderPayloads.value.filterNot { it.resolvedId in removed }
        val order = _folderOrder.value.filterNot { it in removed }
        _folderPayloads.value = folders
        _folderOrder.value = order
        persistFolders(folders, order)
    }

    suspend fun setFolderOrder(order: List<String>) {
        _folderOrder.value = order
        persistFolders(_folderPayloads.value, order)
    }

    /** The server's answer to a folder change replaces the folder, as the original's applyPayload. */
    suspend fun replaceFolder(folder: ChatFolderPayload) {
        val updated = _folderPayloads.value.map { if (it.resolvedId == folder.resolvedId) folder else it }
            .let { list -> if (list.any { it.resolvedId == folder.resolvedId }) list else list + folder }
        _folderPayloads.value = updated
        persistFolders(updated, _folderOrder.value)
        applyFolderState(updated)
    }

    /** Pinning lives in the all-chats folder's `favorites`; `favIndex` is its 1-based place. */
    private suspend fun applyFavorites(folders: List<ChatFolderPayload>) {
        val favorites = folders.firstOrNull { it.resolvedId == ALL_CHATS_FOLDER_ID }?.favoriteIds() ?: return
        writeMutex.withLock { dao.applyFavorites(accountId, favorites) }
    }

    private suspend fun onFoldersPush(payload: kotlinx.serialization.json.JsonObject) {
        val folders = payload["folders"]?.let {
            runCatching {
                ProtocolJson.decodeFromJsonElement(ListSerializer(ChatFolderPayload.serializer()), it)
            }.getOrNull()
        }
        if (folders != null) {
            val order = payload["foldersOrder"]?.let {
                runCatching { ProtocolJson.decodeFromJsonElement(ListSerializer(String.serializer()), it) }.getOrNull()
            } ?: _folderOrder.value
            _folderPayloads.value = folders
            _folderOrder.value = order
            persistFolders(folders, order)
            applyFolderState(folders)
            return
        }
        payload["folder"]?.let {
            runCatching { ProtocolJson.decodeFromJsonElement(ChatFolderPayload.serializer(), it) }.getOrNull()
        }?.let { replaceFolder(it) }
    }

    val chats: StateFlow<List<ChatPreview>> = parsed
        .map { list -> list.map { it.preview } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val folders: StateFlow<List<ChatFolder>> = combine(
        parsed,
        _folderPayloads,
        _folderOrder,
    ) { chats, payloads, order -> buildFolders(chats, payloads, order) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun observePushes() {
        scope.launch {
            Api.pushes.collect { push ->
                surviving("chat list push") {
                    when (push) {
                        is ServerPush.Message -> onMessagePush(push)
                        is ServerPush.Mark -> onMarkPush(push)
                        is ServerPush.MessagesDeleted -> onDeletePush(push)
                        is ServerPush.Presence -> contacts.rememberPresence(push.userId, push.status, push.seen)
                        is ServerPush.Unsupported ->
                            if (push.rawOpcode == Opcode.NOTIF_FOLDERS.wireValue) onFoldersPush(push.payload)
                        else -> Unit
                    }
                }
            }
        }
        scope.launch {
            Api.authorized.collect { authorized -> if (authorized) resumePagination() }
        }
    }

    /**
     * A dropped connection leaves the chat list half-paginated; the marker outlives it in
     * `sync_state`, so paging picks up where it stopped instead of waiting for a re-login.
     */
    private fun resumePagination() {
        if (paginationJob?.isActive == true) return
        paginationJob = scope.launch {
            val marker = database.syncState()
                .value(accountId, SyncKeys.CHAT_MARKER)
                ?.toLongOrNull()
                ?: return@launch
            if (marker > 0L) paginate(marker)
        }
    }

    suspend fun hydrate(): Boolean {
        val sync = database.syncState()
        sync.value(accountId, SyncKeys.FOLDERS)?.let { raw ->
            _folderPayloads.value = runCatching {
                ProtocolJson.decodeFromString(ListSerializer(ChatFolderPayload.serializer()), raw)
            }.getOrDefault(emptyList())
        }
        sync.value(accountId, SyncKeys.FOLDERS_ORDER)?.let { raw ->
            _folderOrder.value = runCatching {
                ProtocolJson.decodeFromString(ListSerializer(String.serializer()), raw)
            }.getOrDefault(emptyList())
        }
        archiveOnServer = sync.value(accountId, SyncKeys.ARCHIVE_ON_SERVER) != null
        val hasChats = dao.count(accountId) > 0
        if (hasChats) _loaded.value = true
        return hasChats
    }

    fun chatsIn(folder: ChatFolder, rows: List<ChatPreview> = chats.value): List<ChatPreview> {
        val ids = membership[folder.id] ?: return rows
        return rows.filter { it.id in ids }
    }

    fun searchLocal(query: String, savedMessagesTitle: String): List<ChatPreview> {
        val term = query.trim()
        if (term.isEmpty() || !_loaded.value) return emptyList()
        return chats.value.filter { chat ->
            val title = if (chat.isSavedMessages) savedMessagesTitle else chat.title
            title?.contains(term, ignoreCase = true) == true
        }
    }

    fun meta(chatId: Long): ChatMeta? {
        val chat = snapshot.value[chatId] ?: archivedPayloads.value[chatId]
            ?: transientChats[chatId]?.takeUnless { it.type == "DIALOG" && it.participants.isEmpty() }
            ?: dialogStandIn(chatId) ?: transientChats[chatId] ?: return null
        val meta = ChatListParser.meta(chat, chatId, accountId, contacts::get)
        val bot = BotDialog.from(chat, accountId, contacts::knownBot) ?: return meta
        return meta.copy(bot = bot)
    }

    internal suspend fun storedBot(chatId: Long): BotDialog? {
        val row = dao.chat(accountId, chatId) ?: return null
        return BotDialog.from(ChatEntityMapper.toPayload(row), accountId, contacts::knownBot)
    }

    internal suspend fun setBotSuspended(chatId: Long, suspended: Boolean) {
        writeMutex.withLock {
            applyToChat(chatId) { it.copy(isSuspended = suspended) }
        }
    }

    /**
     * A dialog opened from somewhere that did not [rememberDialog] (a contact card, a member, a
     * reaction's author) and never written in: its id is the peer's xor the account's, so a known
     * peer gives it its name and picture instead of the bare "Chat".
     */
    private fun dialogStandIn(chatId: Long): ChatPayload? {
        val peerId = dialogPeerOf(chatId) ?: return null
        val peer = contacts.get(peerId) ?: return null
        return ChatPayload.transient(
            id = chatId,
            type = "DIALOG",
            title = peer.name,
            avatarUrl = peer.avatarUrl,
            participants = mapOf(accountId to 0L, peerId to 0L),
        )
    }

    private fun dialogPeerOf(chatId: Long): Long? =
        if (accountId == 0L || chatId <= 0L) null else (chatId xor accountId).takeIf { it > 0L && it != accountId }

    /** Asks for the peer of a dialog nothing is known of, so [metaFlow] can name it. */
    suspend fun resolveUnknownDialog(chatId: Long) {
        if (meta(chatId) != null) return
        val peerId = dialogPeerOf(chatId) ?: return
        contacts.resolve(setOf(peerId))
    }

    fun lastMessageOf(chatId: Long): ContentMessagePayload? =
        (snapshot.value[chatId] ?: archivedPayloads.value[chatId])?.lastMessage

    fun payloadOf(chatId: Long): ChatPayload? = snapshot.value[chatId] ?: archivedPayloads.value[chatId]

    /** Who may delete a group or channel: its owner only, as MAX 26.45.0 offers it. */
    fun isOwner(chatId: Long): Boolean {
        val chat = snapshot.value[chatId] ?: archivedPayloads.value[chatId] ?: return false
        return chat.resolvedOwner == accountId
    }

    /** The owner or an admin. */
    fun isAdmin(chatId: Long): Boolean {
        val chat = snapshot.value[chatId] ?: archivedPayloads.value[chatId] ?: return false
        return chat.resolvedOwner == accountId || accountId in chat.adminIds()
    }

    fun lastEventTimeOf(chatId: Long): Long =
        (snapshot.value[chatId] ?: archivedPayloads.value[chatId])?.resolvedLastEventTime ?: 0L

    fun rememberSearchChat(id: Long, type: String, title: String, avatarUrl: String?) {
        rememberSearchChat(ChatPayload.transient(id, type, title, avatarUrl))
    }

    fun rememberDialog(peerId: Long, name: String, avatarUrl: String?) {
        if (accountId == 0L || peerId == 0L) return
        contacts.remember(peerId, name, false, avatarUrl)
        rememberSearchChat(
            ChatPayload.transient(
                id = peerId xor accountId,
                type = "DIALOG",
                title = name,
                avatarUrl = avatarUrl,
                participants = mapOf(accountId to 0L, peerId to 0L),
            ),
        )
    }

    fun applyIncomingMessage(chatId: Long, message: ContentMessagePayload, incrementUnread: Boolean) {
        updateChat(chatId) { applyMention(applyControl(it.withLastMessage(message, incrementUnread), message), message) }
    }

    /**
     * A message naming the account (a USER_MENTION of it) becomes the row's `lastMentionMessageId`, which
     * the server sends only with the whole chat (LOGIN, CHAT_INFO), never with the message push.
     */
    internal fun applyMention(chat: ChatPayload, message: ContentMessagePayload): ChatPayload {
        if (message.resolvedSender == accountId) return chat
        val id = message.resolvedId?.toLongOrNull()?.takeIf { it > 0 } ?: return chat
        val mentioned = message.elements.any { it.type == "USER_MENTION" && it.resolvedEntityId == accountId }
        val known = chat.lastMentionMessageId.longValue() ?: 0L
        return if (mentioned && id > known) chat.copy(lastMentionMessageId = JsonPrimitive(id)) else chat
    }

    /**
     * What a control message says about the chat itself goes onto its row: a pin, and — someone
     * renamed the group or gave it a picture — the new title (`title`) and picture (`url`, the
     * original's `imageUrl`). The picture used to change only in the pill inside the chat, and the
     * list and the header kept the old one until the next LOGIN.
     */
    internal fun applyControl(chat: ChatPayload, message: ContentMessagePayload): ChatPayload {
        val control = message.attaches.firstOrNull { it.type.equals("CONTROL", ignoreCase = true) }
        return when (control?.event) {
            "botStarted" -> if (message.resolvedSender == accountId) chat.copy(isSuspended = false) else chat
            "pin" -> chat.withPinnedMessage(control.pinnedMessage)
            "unpin" -> chat.withPinnedMessage(null)
            "icon", "changeIcon" -> (control.url ?: control.baseUrl)?.takeIf { it.isNotBlank() }
                ?.let { chat.copy(baseIconUrl = it) } ?: chat
            "title" -> control.title?.takeIf { it.isNotBlank() }?.let { chat.copy(title = it) } ?: chat
            else -> chat
        }
    }

    /** A null [messageId] unpins. The server answers with the chat it stored. */
    suspend fun setPinnedMessage(chatId: Long, messageId: Long?): Boolean {
        val stored = try {
            source.setPinnedMessage(chatId, messageId)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        val pinned = messageId?.let {
            stored?.pinnedMessage
                ?: database.messages().byId(accountId, it.toString())
                    ?.let(ChatEntityMapper::toMessagePayload)
        }
        writeMutex.withLock { applyToChat(chatId) { chat -> chat.withPinnedMessage(pinned) } }
        return true
    }

    suspend fun setPinVisible(chatId: Long, pinId: Long, visible: Boolean): Boolean = pinVisibilityMutex.withLock {
        suspend fun setLocal(show: Boolean) = writeMutex.withLock {
            var changed = false
            applyToChat(chatId) { chat ->
                if (chat.pinnedMessage?.resolvedId?.toLongOrNull() != pinId || chat.hidePinnedMessage != show) return@applyToChat chat
                changed = true
                chat.copy(hidePinnedMessage = !show)
            }
            changed
        }
        if (!setLocal(visible)) return true
        var accepted = false
        try {
            accepted = source.setPinVisible(chatId, visible) == visible
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        } finally {
            if (!accepted) withContext(NonCancellable) { setLocal(!visible) }
        }
        accepted
    }

    fun payloadFlow(chatId: Long): Flow<ChatPayload?> = combine(snapshot, archivedPayloads) { listed, archived ->
        listed[chatId] ?: archived[chatId]
    }.distinctUntilChanged()

    /**
     * The chat's meta as it changes — and as its people become known: a dialog's title and picture
     * are its peer's, and a dialog opened from a link or a search is not in the list, so its row never
     * changes; the name that came a moment later never reached the header, which said "Chat".
     */
    fun metaFlow(chatId: Long): Flow<ChatMeta?> = combine(
        snapshot.map { it[chatId] }.distinctUntilChanged(),
        archivedPayloads.map { it[chatId] }.distinctUntilChanged(),
        contacts.revision,
    ) { _, _, _ -> meta(chatId) }
        .distinctUntilChanged()

    /**
     * Messages are gone — deleted here or, through NOTIF_MSG_DELETE (142), anywhere else. When
     * the list's last message is among them, the newest stored message still standing takes
     * its place, or the preview clears: the row kept naming a deleted message until the next
     * login re-applied the snapshot.
     */
    /**
     * NOTIF_CHAT (135), `{chat}`: the whole chat after a change — renamed, a new picture, members,
     * an admin's right, a call, a history cleared or the chat deleted on another device. What it
     * means is [ChatPushEffect], MAX's own reading; what is stored is the push
     * laid over the stored row, so a key the server leaves out keeps its value. A chat not yet held
     * is stored whole.
     */
    suspend fun applyChatPush(payload: JsonObject) {
        val incoming = payload["chat"] as? JsonObject ?: return
        val id = (incoming["id"] as? JsonPrimitive)?.longOrNull ?: return
        val stored = writeMutex.withLock {
            val row = dao.chat(accountId, id)
            val current = row?.let(ChatEntityMapper::toPayload)
            val merged = if (current == null) {
                incoming
            } else {
                val encoded = ProtocolJson.encodeToJsonElement(ChatPayload.serializer(), current)
                JsonObject((encoded as? JsonObject).orEmpty() + incoming)
            }
            val decoded = runCatching { ProtocolJson.decodeFromJsonElement(ChatPayload.serializer(), merged) }.getOrNull()
                ?: return
            val chat = if (current != null && current.pinnedMessage?.resolvedId != decoded.pinnedMessage?.resolvedId) {
                decoded.copy(hidePinnedMessage = false)
            } else decoded
            if (row == null && chat.type == null) return
            val effect = if (current == null) {
                if (chat.status == "REMOVED") ChatPushEffect.Ignore else ChatPushEffect.Store
            } else {
                ChatPushEffect.of(
                    storedCreated = current.created.longValue(),
                    created = incoming["created"]?.longValue(),
                    status = chat.status,
                    hasLastMessage = incoming["lastMessage"].let { it != null && it !is JsonNull },
                    newMessages = incoming["newMessages"]?.longValue() ?: 0L,
                    lastEventTime = incoming["lastEventTime"]?.longValue(),
                )
            }
            when (effect) {
                ChatPushEffect.Ignore -> return
                ChatPushEffect.Remove -> {
                    HistoryGapStore(accountId, database).clear(id)
                    database.drafts().delete(accountId, id)
                    dao.delete(accountId, id)
                    return
                }
                is ChatPushEffect.ClearHistory -> {
                    HistoryGapStore(accountId, database).clear(id, effect.upTo)
                    val standing = database.messages().latest(accountId, id, 1).firstOrNull()
                        ?.let(ChatEntityMapper::toMessagePayload)
                    val cleared = chat.copy(lastMessage = standing, newMessages = null, markedAsUnread = false)
                    store(listOf(cleared), config = null)
                    cleared
                }
                ChatPushEffect.Store -> {
                    store(listOf(chat), config = null)
                    chat
                }
            }
        }
        contacts.resolve(ChatListParser.dialogPeers(listOf(stored), accountId))
    }

    /**
     * NOTIF_CONFIG (134), its chats: a chat muted or unmuted on another device. Pins come with the
     * folders (NOTIF_FOLDERS), so only `dontDisturbUntil` is read here.
     */
    suspend fun applyConfigPush(payload: JsonObject) {
        val chatsConfig = configSection(payload, "chats") ?: return
        chatsConfig.forEach { (key, value) ->
            val chatId = key.toLongOrNull() ?: return@forEach
            val until = ((value as? JsonObject)?.get("dontDisturbUntil") as? JsonPrimitive)?.longOrNull ?: return@forEach
            setDontDisturb(listOf(chatId), until)
        }
    }

    /** An edit of the chat's last message reaches its row; its time and the unread count stay. */
    fun messageEdited(chatId: Long, message: ContentMessagePayload) {
        val id = message.resolvedId ?: return
        updateChat(chatId) { chat ->
            if (chat.lastMessage?.resolvedId == id) chat.copy(lastMessage = message) else chat
        }
    }

    suspend fun messagesDeleted(chatId: Long, messageIds: Collection<String>) {
        if (messageIds.isEmpty()) return
        writeMutex.withLock {
            val last = (snapshot.value[chatId] ?: archivedPayloads.value[chatId])?.lastMessage ?: return
            if (last.resolvedId !in messageIds) return
            val standing = database.messages().latest(accountId, chatId, 1).firstOrNull()
                ?.let(ChatEntityMapper::toMessagePayload)
            applyToChat(chatId) { it.copy(lastMessage = standing, markedAsUnread = standing != null && it.markedAsUnread) }
        }
    }

    private suspend fun onDeletePush(push: ServerPush.MessagesDeleted) {
        database.messages().markDeletedAll(accountId, push.messageIds)
        messagesDeleted(push.chatId, push.messageIds)
    }

    fun clearLastMessage(chatId: Long) {
        updateChat(chatId) { it.copy(lastMessage = null, newMessages = null, markedAsUnread = false) }
    }

    suspend fun markChatUnreadLocal(chatId: Long, unread: Int?) {
        writeMutex.withLock { applyToChat(chatId) { it.markedUnread(unread) } }
    }

    fun markChatReadLocal(chatId: Long, mark: Long) {
        updateChat(chatId) { it.withReadMark(accountId, mark, clearUnread = true) }
    }

    fun updateReadMark(chatId: Long, userId: Long, mark: Long) {
        updateChat(chatId) { it.withReadMark(userId, mark) }
    }

    suspend fun applyLoginSnapshot(payload: LoginResponse) {
        paginationJob?.cancel()
        presence = payload.presence
        payload.presence.forEach { (key, state) ->
            key.toLongOrNull()?.let {
                contacts.rememberPresence(it, state.resolvedStatus, state.resolvedSeen)
            }
        }
        writeMutex.withLock { store(payload.chats, payload.config.chats) }
        historyHeads.value = HistoryHead.from(payload.chats)
        contacts.resolve(ChatListParser.dialogPeers(payload.chats, accountId))

        fetchFolders(payload.config)?.let { (folders, order) ->
            _folderPayloads.value = folders
            _folderOrder.value = order
            persistFolders(folders, order)
            applyFolderState(folders)
        }
        _loaded.value = true

        if (payload.chatMarker > 0L) {
            database.syncState().put(accountId, SyncKeys.CHAT_MARKER, payload.chatMarker.toString())
            paginationJob = scope.launch { paginate(payload.chatMarker) }
        }
    }

    private fun parseRows(rows: List<ChatEntity>): List<ParsedChat> {
        val payloads = LinkedHashMap<Long, ChatPayload>(rows.size)
        val config = HashMap<String, ChatConfigPayload>(rows.size)
        val out = ArrayList<ParsedChat>(rows.size)
        for (row in rows) {
            val cached = decoded[row.id]
            val payload = if (cached != null && cached.first == row.payload) {
                cached.second
            } else {
                ChatEntityMapper.toPayload(row).also { decoded[row.id] = row.payload to it }
            }
            payloads[row.id] = payload
            config[row.id.toString()] = row.config()
            ChatListParser.parse(payload, accountId, config, presence, contacts::get)?.let(out::add)
        }
        decoded.keys.retainAll(payloads.keys)
        snapshot.value = payloads
        return ChatListParser.order(out)
    }

    private fun buildFolders(
        chats: List<ParsedChat>,
        payloads: List<ChatFolderPayload>,
        order: List<String>,
    ): List<ChatFolder> {
        val all = ChatFolder(ALL_CHATS_FOLDER_ID, "", null, isAllChats = true)
        val membershipOut = HashMap<String, Set<Long>?>().apply { put(all.id, null) }
        val result = arrayListOf(all)
        val orderIndex = order.withIndex().associate { it.value to it.index }
        val contactIds = contacts.savedContactIds
        payloads.mapNotNull(FolderParser::parse)
            .filterNot(FolderParser::isAllFolder)
            .filterNot { it.id == ARCHIVE_FOLDER_ID }
            .sortedBy { orderIndex[it.id] ?: Int.MAX_VALUE }
            .forEach { folder ->
                val ids = chats
                    .filter { FolderParser.matches(it, folder, accountId, contactIds) }
                    .mapTo(LinkedHashSet()) { it.id }
                result.add(ChatFolder(folder.id, folder.title, ids.toList()))
                membershipOut[folder.id] = ids
            }
        membership = membershipOut
        return result
    }

    internal suspend fun onMessagePush(push: ServerPush.Message) {
        if (push.chatId == openChatId) return
        val message = push.message
        outbox()?.settleEcho(push.chatId, message)
        when (message.status) {
            "EDITED" -> return messageEdited(push.chatId, message)
            "REMOVED" -> {
                val id = message.resolvedId ?: return
                database.messages().markDeleted(accountId, listOf(id))
                return messagesDeleted(push.chatId, listOf(id))
            }
        }
        if (dao.chat(accountId, push.chatId) == null && !fetchUnknown(push.chatId, message)) return
        val sender = message.resolvedSender
        if (sender != 0L) contacts.resolve(setOf(sender))
        applyIncomingMessage(push.chatId, message, incrementUnread = sender != accountId)
    }

    /**
     * The account's own mark, read on another device, clears the count here too — the server's
     * figure when it gives one, else nothing unread once the mark has reached the last message
     * (the original's `_handleNotifMark`). It used to move only the mark, and the badge stayed
     * until the next login.
     */
    private fun onMarkPush(push: ServerPush.Mark) {
        if (push.userId == 0L) return
        if (push.setAsUnread) {
            if (push.userId == accountId) updateChat(push.chatId) { it.markedUnread(push.unread) }
            return
        }
        if (push.mark == 0L) return
        if (push.userId == accountId) {
            updateChat(push.chatId) { chat ->
                val unread = push.unread ?: if ((chat.lastMessage?.resolvedTime ?: 0L) <= push.mark) 0 else null
                val read = chat.withReadMark(accountId, push.mark, clearUnread = unread == 0)
                if (unread != null) read.copy(newMessages = jsonNumber(unread)) else read
            }
            return
        }
        if (push.chatId != openChatId) updateReadMark(push.chatId, push.userId, push.mark)
    }

    /**
     * A message for a chat the list does not hold — the account was just written to for the
     * first time, or added to a group: the chat is asked for (CHAT_INFO, as the original's
     * `_handleNotifMessage`) and stored, or it stayed out of the list until the next login.
     * False when it could not be had. True only when the message still has to be applied — the
     * fetched row may already carry it as its last message and its unread count.
     */
    private suspend fun fetchUnknown(chatId: Long, message: ContentMessagePayload): Boolean {
        val chat = runCatching {
            source.chat(chatId)
        }.getOrNull() ?: return false
        writeMutex.withLock { store(listOf(chat), config = null) }
        contacts.resolve(ChatListParser.dialogPeers(listOf(chat), accountId))
        return chat.lastMessage?.resolvedId != message.resolvedId
    }

    /** A chat seen through a link before it is joined: kept in memory only, never in the list. */
    fun rememberLinkedChat(chat: ChatPayload) = rememberSearchChat(chat)

    private fun rememberSearchChat(chat: ChatPayload) {
        val id = chat.resolvedIdOrNull ?: return
        transientChats[id] = chat
        while (transientChats.size > TRANSIENT_LIMIT) transientChats.remove(transientChats.keys.first())
    }

    private fun updateChat(chatId: Long, transform: (ChatPayload) -> ChatPayload) {
        scope.launch {
            writeMutex.withLock {
                applyToChat(chatId, transform)
            }
        }
    }

    private suspend fun applyToChat(chatId: Long, transform: (ChatPayload) -> ChatPayload) {
        val row = dao.chat(accountId, chatId) ?: return
        val updated = transform(ChatEntityMapper.toPayload(row))
        val entity = ChatEntityMapper.toEntity(updated, accountId, row.config(), row.archived)
            ?: return
        dao.upsertWithParticipants(
            accountId,
            listOf(entity),
            ChatEntityMapper.toParticipants(updated, accountId),
        )
    }

    /**
     * [config] is the LOGIN snapshot's per-chat settings and is authoritative for the chats it
     * covers; a page of CHATS_LIST carries none, so the stored mute and pin are kept — they used
     * to be wiped by every page after the first.
     */
    /**
     * The mute deadline is written under the same mutex as every read-modify-write of a chat
     * row: written beside one, it was overwritten by the row it had read a moment before.
     */
    suspend fun setDontDisturb(chatIds: List<Long>, until: Long) {
        writeMutex.withLock { dao.setDontDisturb(accountId, chatIds, until) }
    }

    private suspend fun store(chats: List<ChatPayload>, config: Map<String, ChatConfigPayload>?) {
        val archived = serverArchive() ?: dao.archivedIds(accountId).toSet()
        val entities = chats.mapNotNull { chat ->
            val stored = if (config == null) dao.chat(accountId, chat.resolvedId) else null
            val missingIdentity = chat.type.isNullOrBlank() || (chat.type != "DIALOG" && chat.owner == null)
            val complete = if (stored != null && missingIdentity) {
                val previous = ChatEntityMapper.toPayload(stored)
                chat.withMissingIdentity(previous.type, previous.resolvedOwner)
            } else chat
            ChatEntityMapper.toEntity(
                chat = complete,
                accountId = accountId,
                config = config?.get(chat.resolvedId.toString()) ?: stored?.config(),
                archived = chat.resolvedId in archived,
            )
        }
        if (entities.isEmpty()) return
        val participants = chats.flatMap { ChatEntityMapper.toParticipants(it, accountId) }
        dao.upsertWithParticipants(accountId, entities, participants)
        outbox()?.settleLastMessages(chats)
    }

    private suspend fun paginate(startMarker: Long) {
        var marker = startMarker
        var page = 0
        while (page < MAX_PAGES && scope.isActive) {
            page++
            val response: ChatsListResponse = runCatching {
                source.page(marker, PAGE)
            }.getOrNull() ?: return
            if (response.chats.isEmpty()) break
            writeMutex.withLock { store(response.chats, config = null) }
            historyHeads.update { heads -> HistoryHead.append(heads, response.chats) }
            contacts.resolve(ChatListParser.dialogPeers(response.chats, accountId))
            val next = response.marker
            if (next == 0L || next == marker || response.chats.size < PAGE) break
            marker = next
            database.syncState().put(accountId, SyncKeys.CHAT_MARKER, marker.toString())
        }
        database.syncState().put(accountId, SyncKeys.CHAT_MARKER, PAGINATION_DONE)
    }

    private suspend fun persistFolders(folders: List<ChatFolderPayload>, order: List<String>) {
        val sync = database.syncState()
        sync.put(
            accountId,
            SyncKeys.FOLDERS,
            ProtocolJson.encodeToString(ListSerializer(ChatFolderPayload.serializer()), folders),
        )
        sync.put(
            accountId,
            SyncKeys.FOLDERS_ORDER,
            ProtocolJson.encodeToString(ListSerializer(String.serializer()), order),
        )
    }

    /**
     * Null when the folders could not be had: what is stored stays. A failed FOLDERS_GET used to
     * fall back to the login's embedded list — empty on most accounts — and wiped the tabs, on
     * disk too, until a later login went better.
     */
    private suspend fun fetchFolders(config: LoginConfigPayload): Pair<List<ChatFolderPayload>, List<String>>? {
        val response = runCatching {
            source.folders()
        }.getOrNull()
        if (response != null && response.folders.isNotEmpty()) return response.folders to response.resolvedOrder()
        val embedded = config.chatFolders
        if (embedded != null && embedded.folders.isNotEmpty()) return embedded.folders to embedded.resolvedOrder()
        return if (response != null) emptyList<ChatFolderPayload>() to emptyList() else null
    }

    private fun ChatEntity.config() = ChatConfigPayload(
        favIndex = jsonNumber(favIndex),
        dontDisturbUntil = jsonNumber(dontDisturbUntil),
    )

    private companion object {
        const val PAGINATION_DONE = "0"
        const val PAGE = 50
        const val MAX_PAGES = 200
        const val TRANSIENT_LIMIT = 100
    }
}
