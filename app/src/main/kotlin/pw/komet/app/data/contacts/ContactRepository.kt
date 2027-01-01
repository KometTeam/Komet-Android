package pw.komet.app.data.contacts

import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import pw.komet.app.data.webapp.MiniApps
import pw.komet.app.backend.protocol.ProtocolJson
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.ContactPresencePayload
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.core.database.put
import java.util.concurrent.ConcurrentHashMap

/**
 * The address book (CONTACTS_GET, 8) fetched once plus on-demand CONTACT_INFO (32) for
 * unsaved peers. Chats, calls and the Contacts tab share it, so one fetch serves all.
 * Rows live in Room; [refs] mirrors them because parsing needs a synchronous lookup.
 */
class ContactRepository(
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val database: KometDatabase,
    private val source: ContactSource,
) {
    private val dao = database.contacts()
    private val addressBookMutex = Mutex()
    private val refs = ConcurrentHashMap<Long, ContactRef>()
    private val presence = ConcurrentHashMap<Long, ContactPresence>()

    private val _savedContactIds = MutableStateFlow<Set<Long>>(emptySet())
    val savedIds = _savedContactIds.asStateFlow()
    val savedContactIds: Set<Long> get() = _savedContactIds.value

    private val _fetched = MutableStateFlow(false)

    val addressBook: StateFlow<List<ContactEntry>> = dao.observeAddressBook(accountId)
        .map { rows -> rows.map(ContactEntityMapper::toEntry) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val loaded: StateFlow<Boolean> = combine(addressBook, _fetched) { book, fetched ->
        fetched || book.isNotEmpty()
    }.stateIn(scope, SharingStarted.Eagerly, false)

    /** Lets lists re-render once late-resolved names arrive. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun get(id: Long): ContactRef? = refs[id]

    private val bots = java.util.concurrent.ConcurrentHashMap<Long, Boolean>()

    /**
     * Whether [id] is a bot — its contact's `options` carry "BOT". Kept in memory, as the flag
     * is not stored with the contact; asked of the server once when not yet seen.
     */
    /** What is known of [id] being a bot without asking: null until its contact has been seen. */
    fun knownBot(id: Long): Boolean? = bots[id]

    private val miniApps = java.util.concurrent.ConcurrentHashMap<Long, Boolean>()

    /** Whether [id] is a bot with a mini app — its `options` carry `HAS_WEBAPP` (or one of its other spellings); null until seen. */
    fun knownMiniApp(id: Long): Boolean? = miniApps[id]

    suspend fun isBot(id: Long): Boolean {
        bots[id]?.let { return it }
        runCatching {
            store(source.byIds(listOf(id)), saved = false)
        }
        return bots[id] ?: false
    }

    /**
     * Kept in memory only, and shared so a screen opened later can show a peer's status
     * straight away instead of blanking until its own request returns.
     */
    fun presenceOf(id: Long): ContactPresence? = presence[id]

    /** The people as the server describes them now, nothing stored; throws on failure. */
    suspend fun profiles(ids: List<Long>): List<ContactPayload> = source.byIds(ids).also { contacts ->
        if (rememberBotOptions(contacts)) _revision.update { it + 1 }
    }

    suspend fun photos(userId: Long, offset: Int): ContactPhotoPage {
        require(userId > 0 && offset >= 0)
        return source.photos(userId, offset)
    }

    /** Who of [ids] is online now, nothing stored; throws on failure. */
    suspend fun presences(ids: List<Long>): Map<Long, ContactPresencePayload> = source.presence(ids)

    /** CONTACT_UPDATE ADD with no name of one's own; the server's card of the person, or null. Throws. */
    suspend fun addReturning(id: Long): ContactPayload? = source.add(id, null)

    /** Asks the server whether [id] is online now and remembers it; null when it did not say. */
    suspend fun fetchPresence(id: Long): ContactPresencePayload? {
        val state = runCatching { source.presence(listOf(id))[id] }.getOrNull() ?: return null
        rememberPresence(id, state.resolvedStatus, state.resolvedSeen)
        return state
    }

    private val _presenceRevision = MutableStateFlow(0)

    /**
     * Bumped when someone's status changes — apart from [revision], which re-parses the whole
     * chat list: presence pushes are frequent, and only the online dots depend on them.
     */
    val presenceRevision: StateFlow<Int> = _presenceRevision.asStateFlow()

    fun rememberPresence(id: Long, status: Int, seen: Long) {
        if (id == 0L) return
        val next = ContactPresence(status, seen)
        if (presence.put(id, next) != next) _presenceRevision.value++
    }

    suspend fun hydrate() {
        val stored = dao.all(accountId)
        stored.forEach { refs[it.id] = ContactEntityMapper.toRef(it) }
        _savedContactIds.value = stored.filter { it.saved }.mapTo(HashSet()) { it.id }
        _fetched.value = database.syncState().value(accountId, SyncKeys.ADDRESS_BOOK_LOADED) == "1"
        _revision.value++
    }

    /**
     * Someone's name and picture, as a chat, a member list or a search shows them. A person
     * already stored keeps their phone, badge and place in the address book: the whole row used
     * to be replaced, and opening a saved contact's profile wiped the phone they were found by.
     */
    fun remember(id: Long, name: String, verified: Boolean, avatarUrl: String?) {
        if (id == 0L || name.isBlank()) return
        val known = refs[id]
        val ref = ContactRef(name, verified || known?.verified == true, avatarUrl ?: known?.avatarUrl)
        refs[id] = ref
        _revision.value++
        val saved = id in _savedContactIds.value
        scope.launch {
            if (dao.learn(accountId, id, name, verified, avatarUrl) == 0) {
                dao.upsert(listOf(ContactEntityMapper.fromRef(ref, accountId, id, saved)))
            }
        }
    }

    fun rememberSaved(id: Long, name: String, phone: String, verified: Boolean, avatarUrl: String?) {
        if (id == 0L || name.isBlank()) return
        val ref = ContactRef(name, verified, avatarUrl)
        refs[id] = ref
        _savedContactIds.value = _savedContactIds.value + id
        _revision.value++
        scope.launch {
            dao.upsert(
                listOf(ContactEntityMapper.fromRef(ref, accountId, id, saved = true, phone = phone)),
            )
        }
    }

    /**
     * CONTACT_UPDATE (34) with ADD, as a shared contact card adds one: the server's answer names
     * the contact when it has one, otherwise the name on the card is kept.
     */
    suspend fun add(id: Long, firstName: String, phone: String): Boolean {
        if (id == 0L) return false
        val returned = try {
            source.add(id, firstName.ifBlank { null })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        rememberSaved(
            id = id,
            name = returned?.let(::contactName) ?: firstName,
            phone = returned?.resolvedPhone?.takeIf { it != 0L }?.toString() ?: phone,
            verified = false,
            avatarUrl = returned?.baseUrl?.takeIf { it.isNotEmpty() },
        )
        return true
    }

    sealed interface AddResult {
        data class Added(val id: Long, val name: String, val avatarUrl: String?) : AddResult
        data object NotFound : AddResult
        data object Failed : AddResult
    }

    /** The "New contact" card: [phone] is `+` and digits. */
    suspend fun addByPhone(phone: String, firstName: String, lastName: String): AddResult {
        val contact = try {
            source.addByPhone(phone, firstName.trim(), lastName.trim()) ?: return AddResult.NotFound
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return AddResult.Failed
        }
        store(listOf(contact), saved = true)
        _savedContactIds.value = _savedContactIds.value + contact.resolvedId
        return AddResult.Added(
            id = contact.resolvedId,
            name = contactName(contact) ?: firstName.trim(),
            avatarUrl = contact.baseUrl?.takeIf { it.isNotEmpty() },
        )
    }

    /** CONTACT_UPDATE (34) with UPDATE: the names the account keeps for this contact. */
    suspend fun rename(id: Long, firstName: String, lastName: String): Boolean {
        val renamed = try {
            source.rename(id, firstName.trim(), lastName.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        renamed?.let { store(listOf(it), saved = true) }
        return true
    }

    /** CONTACT_UPDATE (34) with REMOVE. The person stays known by name; they leave the address book. */
    suspend fun remove(id: Long): Boolean {
        try {
            source.remove(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        dao.unsave(accountId, id)
        _savedContactIds.value = _savedContactIds.value - id
        _revision.value++
        return true
    }

    /** Ensures the address book is loaded, then resolves any [peers] not already known. */
    suspend fun resolve(peers: Set<Long>) {
        ensureAddressBook()
        val missing = peers.filterNot { it == 0L || refs.containsKey(it) }
        if (missing.isEmpty()) return
        runCatching {
            store(source.byIds(missing), saved = false)
        }
    }

    suspend fun ensureAddressBook() {
        if (_fetched.value) return
        addressBookMutex.withLock {
            if (_fetched.value) return
            val contacts = runCatching { source.addressBook() }.getOrNull() ?: return
            _savedContactIds.value = store(contacts, saved = true)
            database.syncState().put(accountId, SyncKeys.ADDRESS_BOOK_LOADED, "1")
            _fetched.value = true
        }
    }

    /**
     * The address book as the server has it now. It used to be read once per install — the flag
     * that said so was kept on disk — so a contact added or removed on another device never showed
     * here. Asked at every LOGIN and after a push about someone not in the book; whoever left it is
     * taken out (an empty answer takes nobody out: a book emptied at once is likelier a glitch).
     */
    suspend fun refreshAddressBook() {
        addressBookMutex.withLock {
            val contacts = runCatching { source.addressBook() }.getOrNull() ?: return
            val book = contacts.mapNotNullTo(HashSet()) { it.resolvedId.takeIf { id -> id != 0L } }
            store(contacts, saved = true)
            if (book.isNotEmpty()) {
                dao.savedIds(accountId).filterNot { it in book }.forEach { dao.unsave(accountId, it) }
            }
            _savedContactIds.value = if (book.isEmpty()) _savedContactIds.value else book
            database.syncState().put(accountId, SyncKeys.ADDRESS_BOOK_LOADED, "1")
            _fetched.value = true
            _revision.value++
        }
    }

    private var refreshJob: Job? = null

    /** [refreshAddressBook] a moment later, once for a burst of pushes. */
    fun requestRefresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(REFRESH_DELAY_MILLIS)
            refreshAddressBook()
        }
    }

    /**
     * NOTIF_CONTACT (131): someone's name, picture or badge changed — a contact renamed on another
     * device among them. Stored as a lookup is, so whoever is in the address book stays there.
     */
    suspend fun applyPush(payload: JsonObject): ContactPayload? {
        val raw = payload["contact"] ?: return null
        val contact = runCatching { ProtocolJson.decodeFromJsonElement(ContactPayload.serializer(), raw) }.getOrNull()
            ?: return null
        if (contact.resolvedId == 0L) return null
        store(listOf(contact), saved = false)
        if (contact.resolvedId != accountId && contact.resolvedId !in _savedContactIds.value) requestRefresh()
        return contact
    }

    private fun rememberBotOptions(contacts: List<ContactPayload>): Boolean {
        var changed = false
        contacts.forEach { contact ->
            contact.resolvedId.takeIf { it != 0L }?.let {
                val bot = "BOT" in contact.options
                val wasBot = bots.put(it, bot) == true
                if (wasBot != bot) changed = true
                miniApps[it] = MiniApps.hasMiniApp(contact.options)
            }
        }
        return changed
    }

    /**
     * [saved] marks the address book itself; a lookup of a few people (`saved = false`) keeps
     * those already in it there — it used to take a saved contact out of the book for good the
     * first time their dialog asked whether they were a bot after a restart.
     */
    private suspend fun store(contacts: List<ContactPayload>, saved: Boolean): Set<Long> {
        val botChanged = rememberBotOptions(contacts)
        val book = if (saved) emptySet() else dao.savedIds(accountId).toHashSet()
        val entities = contacts.mapNotNull { ContactEntityMapper.toEntity(it, accountId, saved || it.resolvedId in book) }
        if (entities.isEmpty()) {
            if (botChanged) _revision.update { it + 1 }
            return emptySet()
        }
        entities.forEach { refs[it.id] = ContactEntityMapper.toRef(it) }
        dao.upsert(entities)
        _revision.value++
        return entities.mapTo(HashSet()) { it.id }
    }
}

/** The name the account gave them (CUSTOM) first, as the original's `_preferredNameEntry`, then their own. */
fun contactName(contact: ContactPayload): String? =
    (
        contact.names.firstOrNull { it.type == "CUSTOM" && !it.fullName().isNullOrBlank() }
            ?: contact.names.firstOrNull { it.type == "ONEME" }
            ?: contact.names.firstOrNull()
        )?.fullName()

private const val REFRESH_DELAY_MILLIS = 1_500L
