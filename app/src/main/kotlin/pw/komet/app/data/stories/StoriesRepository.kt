package pw.komet.app.data.stories

import kotlinx.serialization.json.JsonPrimitive
import android.util.Log
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import pw.komet.app.BuildConfig
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pw.komet.app.backend.Api
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.backend.protocol.OutgoingAttachment
import kotlinx.serialization.Serializable
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.intValue
import pw.komet.app.backend.protocol.textValue
import pw.komet.app.core.coroutines.surviving
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.put

class StoryLimitReached : Exception()

enum class StoryAudience(val settings: Int) { Everyone(1), Contacts(2) }

internal fun storyAudienceSettings(settings: Int, audience: StoryAudience): Int {
    val audienceMask = StoryAudience.Everyone.settings or StoryAudience.Contacts.settings
    return (settings and audienceMask.inv()) or audience.settings
}

internal class StoryAudienceConflict : Exception()

internal fun Story.selectedAudience(): StoryAudience =
    if (settings and StoryAudience.Contacts.settings != 0) StoryAudience.Contacts else StoryAudience.Everyone

internal fun storyAudienceRequest(initial: Story, latest: Story, audience: StoryAudience, excluded: Set<Long>): JsonObject {
    val original = initial.blacklistIds.orEmpty().toSet()
    val current = latest.blacklistIds.orEmpty().toSet()
    val changeExclusions = excluded != original && excluded != current
    if (changeExclusions && current != original) throw StoryAudienceConflict()
    return buildJsonObject {
        put("storyId", latest.id)
        // A concurrent audience change also survives a change confined to the exclusion list.
        val unchanged = audience == initial.selectedAudience()
        put("settings", if (unchanged) latest.settings else storyAudienceSettings(latest.settings, audience))
        if (unchanged) put("keepAudience", true)
        if (changeExclusions) put("blacklistIds", buildJsonArray { excluded.forEach { add(it) } })
    }
}

@Serializable
internal data class StorySendRequest(val stories: List<StoryToSend>) {
    companion object {
        fun single(
            cid: Long, media: OutgoingAttachment, audience: StoryAudience, hours: Int, excluded: List<Long>?,
            links: List<StoryLinkLayer> = emptyList(),
        ): StorySendRequest {
            require(hours in STORY_LIFETIMES)
            val story = StoryToSend(cid, audience.settings, media, hours * 3_600_000, excluded, links.map(StoryParser::outgoingLink))
            return StorySendRequest(listOf(story))
        }
    }
}

internal val STORY_LIFETIMES = listOf(6, 12, 24, 48)

@Serializable
private data class SavedStoryExclusions(val time: Long, val ids: List<Long>)

@Serializable
internal data class StoryToSend(
    val cid: Long,
    val settings: Int,
    val media: OutgoingAttachment,
    val expiration: Int,
    val blacklistIds: List<Long>? = null,
    val layers: List<JsonObject> = emptyList(),
)

/** Everything the app knows of stories for one account. */
data class StoriesState(
    val feed: Map<Long, StoryPreview> = emptyMap(),
    val peers: Map<Long, StoryPreview> = emptyMap(),
    val stories: Map<Long, List<Story>> = emptyMap(),
    val hidden: Set<Long> = emptySet(),
    val feedCursor: String? = null,
) {
    fun storyAuthors(): Set<Long> = feed.values.filter { it.owner.isUser }.mapTo(HashSet()) { it.owner.ownerId }

    /** An owner's ring, from the feed or from a look at that owner alone; null when none. */
    fun ring(ownerId: Long, now: Long = System.currentTimeMillis()): StoryPreview? =
        (feed[ownerId] ?: peers[ownerId])?.takeIf { !it.isEmpty && !it.expiredAt(now) && ownerId !in hidden }

    internal fun withFeedPage(
        before: Map<Long, StoryPreview>, page: List<StoryPreview>, first: Boolean, next: String?, now: Long,
    ): StoriesState {
        val merged = if (first) mutableMapOf() else feed.toMutableMap()
        for (ring in page) {
            val id = ring.owner.ownerId
            if (id !in hidden && !ring.isEmpty && !ring.expiredAt(now)) merged[id] = ring
            else merged.remove(id)
        }
        // A live update, read, hide or delete received during the request is newer than its snapshot.
        for ((id, ring) in feed) if (before[id] != ring) merged[id] = ring
        for (id in before.keys) if (id !in feed) merged.remove(id)
        return copy(feed = merged, feedCursor = next)
    }

    internal fun nextRingExpiry(): Long? =
        (feed.values.asSequence() + peers.values.asSequence()).map { it.lastStoryExpirationTime }
            .filter { it > 0 }.minOrNull()

    internal fun expireRings(now: Long): StoriesState {
        val liveFeed = feed.filterValues { !it.expiredAt(now) }
        val livePeers = peers.filterValues { !it.expiredAt(now) }
        return copy(feed = liveFeed, peers = livePeers)
    }
}

/**
 * MAX 26.42.0 stories. STORIES_LIST (208) is the feed of rings, STORIES_GET_BY_OWNER_ID (210) an owner's
 * stories, STORIES_MARK (214) marks one seen, STORIES_REACT (213) likes it, STORIES_DELETE (218)
 * takes the account's own away, NOTIF_STORIES_UPDATE (216) brings one ring changed. Hiding an
 * author is CONTACT_UPDATE (34) HIDE_STORIES / SHOW_STORIES. The feed and the hidden authors are
 * kept in `sync_state`, so the row shows before the network answers; the stories themselves are
 * not kept — their addresses are signed and expire.
 */
class StoriesRepository(
    private val scope: CoroutineScope,
    private val accountId: Long,
    private val database: KometDatabase,
    internal val source: StorySource,
) {
    private val _state = MutableStateFlow(StoriesState())
    val state: StateFlow<StoriesState> = _state.asStateFlow()
    private val _config = MutableStateFlow(StoriesConfig())
    val config: StateFlow<StoriesConfig> = _config.asStateFlow()
    private val _publicationConfigReady = MutableStateFlow(false)
    val publicationConfigReady = _publicationConfigReady.asStateFlow()
    private val _archiveRevision = MutableStateFlow(0L)
    val archiveRevision = _archiveRevision.asStateFlow()
    private val persistLock = Mutex()
    private val peerLock = Mutex()
    private val loadedPeers = mutableMapOf<Long, Long>()
    private val feedLock = Mutex()
    private val visitedCursors = mutableSetOf<String>()

    val ownId: Long get() = accountId

    suspend fun hydrate() {
        val now = System.currentTimeMillis()
        val feed = database.syncState().value(accountId, FEED_KEY)
            ?.let { runCatching { ProtocolJson.parseToJsonElement(it) }.getOrNull() }
            ?.let(StoryParser::previews)
            .orEmpty()
            .filter { !it.isEmpty && !it.expiredAt(now) }
        val hidden = database.syncState().value(accountId, HIDDEN_KEY)
            ?.let { runCatching { ProtocolJson.parseToJsonElement(it) }.getOrNull() as? JsonArray }
            ?.mapNotNull { it.longValue() }
            ?.toSet()
            .orEmpty()
        _state.update { current ->
            current.copy(
                feed = feed.associateBy { it.owner.ownerId } + current.feed,
                hidden = current.hidden + hidden,
            )
        }
    }

    fun observePushes() {
        scope.launch {
            state.map { it.nextRingExpiry() }.distinctUntilChanged().collectLatest { until ->
                if (until != null) {
                    delay((until - System.currentTimeMillis()).coerceAtLeast(0))
                    _state.update { it.expireRings(System.currentTimeMillis()) }
                }
            }
        }
        scope.launch {
            Api.pushes.filterIsInstance<ServerPush.Unsupported>().collect { push ->
                if (push.rawOpcode != Opcode.NOTIF_STORIES_UPDATE.wireValue) return@collect
                surviving("stories push") {
                    val preview = StoryParser.preview(push.payload["storiesPreview"]) ?: return@surviving
                    applyFeedPreview(preview, inFeed = true)
                    persistFeed()
                }
            }
        }
    }

    fun applyServerConfig(server: Map<String, JsonElement>) {
        _config.value = StoryParser.config(server) ?: StoriesConfig()
        _publicationConfigReady.value = true
    }

    /** The feed afresh and the account's own ring; called at every LOGIN. */
    suspend fun refresh() {
        loadFeed()
        loadPeers(listOf(accountId), force = true)
    }

    suspend fun loadFeed(): Boolean = feedLock.withLock { requestPage(INITIAL_CURSOR) }

    suspend fun loadMoreFeed(cursor: String) = feedLock.withLock {
        if (cursor == state.value.feedCursor) requestPage(cursor)
    }

    private suspend fun requestPage(cursor: String): Boolean = try {
        Api.authorized.first { it }
        val before = state.value.feed
        val answer = source.feed(cursor, FEED_COUNT)
        val previews = StoryParser.previews(answer["storiesPreviews"])
        val first = cursor == INITIAL_CURSOR
        if (first) visitedCursors.clear()
        visitedCursors.add(cursor)
        val next = answer["cursor"].textValue()?.takeIf { it.isNotBlank() && it !in visitedCursors }
        _state.update { current ->
            current.withFeedPage(before, previews, first, next, System.currentTimeMillis())
        }
        persistFeed()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (BuildConfig.DEBUG) Log.d(TAG, "feed failed", e)
        false
    }

    /** Ring previews for contacts and profiles. Their media are fetched only when the viewer opens. */
    suspend fun loadPeers(ownerIds: Collection<Long>, force: Boolean = false) = peerLock.withLock {
        val now = SystemClock.elapsedRealtime()
        val freshness = config.value.contentRefreshSeconds * 1000L
        val missing = ownerIds.distinct().filter { id ->
            id > 0 && (force || loadedPeers[id]?.let { now - it < freshness } != true)
        }
        for (chunk in missing.chunked(PEER_CHUNK)) {
            try {
                Api.authorized.first { it }
                loadOwners(chunk.map { StoryOwner(it) }, includeStories = false)
                val loadedAt = SystemClock.elapsedRealtime()
                chunk.forEach { loadedPeers[it] = loadedAt }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Only successful requests start the freshness interval.
            }
        }
    }

    /** An owner's stories, oldest first; what is known already when the server cannot be asked. */
    suspend fun storiesOf(owner: StoryOwner): List<Story> = try {
        Api.authorized.first { it }
        loadOwners(listOf(owner), includeStories = true)
        _state.value.stories[owner.ownerId].orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        _state.value.stories[owner.ownerId].orEmpty()
    }

    private suspend fun storyItemById(owner: StoryOwner, storyId: Long): JsonObject? {
        val answer = source.byId(owner, storyId)
        return (answer["stories"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .firstOrNull { it["id"].longValue() == storyId && StoryParser.owner(it["owner"]) == owner }
    }

    suspend fun storyById(owner: StoryOwner, storyId: Long): Story? = try {
        StoryParser.story(storyItemById(owner, storyId))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Marks a story seen and moves the ring's read count past it at once. */
    suspend fun mark(story: Story) {
        if (story.owner.ownerId == accountId) return
        markLocally(story)
        try {
            source.mark(story.owner, story.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** Puts [reaction] on the story, or takes the account's away with null; false when refused. */
    suspend fun react(story: Story, reaction: StoryReaction?): Boolean = try {
        source.react(story.owner, story.id, reaction)
        replace(story.copy(reaction = reaction))
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    suspend fun setAuthorHidden(ownerId: Long, hidden: Boolean): Boolean {
        try {
            source.setAuthorHidden(ownerId, hidden)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        _state.update { current ->
            if (hidden) {
                current.copy(hidden = current.hidden + ownerId, feed = current.feed - ownerId)
            } else {
                current.copy(hidden = current.hidden - ownerId)
            }
        }
        persistHidden()
        persistFeed()
        if (!hidden) scope.launch { loadFeed() }
        return true
    }

    fun isHidden(ownerId: Long): Boolean = ownerId in _state.value.hidden

    internal suspend fun ownActiveStories(): List<Story> {
        val owner = StoryOwner(accountId)
        val answer = requestOwners(listOf(owner), includeStories = true)
        val raw = answer["peerStories"]
        if (raw != null && raw !is JsonArray) throw kotlinx.serialization.SerializationException("Expected owner stories")
        val page = StoryParser.peerStories(raw)[owner]
        if (page == null && StoryParser.previews(answer["storiesPreviews"]).any { it.owner == owner && !it.isEmpty }) {
            throw kotlinx.serialization.SerializationException("Missing active stories")
        }
        val now = System.currentTimeMillis()
        return page.orEmpty().filter { it.owner == owner && !it.expiredAt(now) }
    }

    /** A reply lost during Activity recreation may already have created the story. */
    suspend fun containsPublishedCid(cid: Long): Boolean {
        if (state.value.stories[accountId].orEmpty().any { it.clientId == cid }) return true
        val owner = StoryOwner(accountId)
        val answer = requestOwners(listOf(owner), includeStories = true)
        return StoryParser.peerStories(answer["peerStories"])[owner].orEmpty().any { it.clientId == cid }
    }

    fun canPublish(): Boolean {
        val own = state.value.ring(accountId)
        return (own?.totalCount ?: 0) < config.value.maxStories
    }

    /** The original seeds "Hide from" with the most recent own story, including expired stories. */
    suspend fun publishingExclusions(): List<Long>? = try {
        rememberExclusions(storyHistory().stories).orEmpty()
    } catch (e: ApiException) {
        if (!e.isStoryHistoryUnsupported()) throw e
        rememberExclusions(ownActiveStories())
    }

    private suspend fun rememberExclusions(stories: List<Story>): List<Long>? = persistLock.withLock {
        val latest = stories.filter { it.owner.isUser && it.owner.ownerId == accountId }.maxByOrNull { it.time }
        val cache = database.syncState()
        val saved = cache.value(accountId, EXCLUSIONS_KEY)?.let {
            ProtocolJson.decodeFromString(SavedStoryExclusions.serializer(), it)
        }
        if (latest == null || (saved != null && latest.time < saved.time)) return@withLock saved?.ids
        val next = SavedStoryExclusions(latest.time, latest.blacklistIds.orEmpty())
        if (next != saved) cache.put(accountId, EXCLUSIONS_KEY, ProtocolJson.encodeToString(SavedStoryExclusions.serializer(), next))
        next.ids
    }

    suspend fun publish(
        cid: Long, media: StoryUpload, audience: StoryAudience, hours: Int, excluded: List<Long>?,
        links: List<StoryLinkLayer> = emptyList(),
    ) {
        scope.ensureActive()
        check(publicationConfigReady.value)
        if (!canPublish()) throw StoryLimitReached()
        check(config.value.blacklistEnabled == (excluded != null))
        require(links.size <= config.value.linkLimit)
        require(hours in STORY_LIFETIMES)
        val answer = source.publish(cid, media, audience, hours, excluded, links)
        val own = StoryParser.preview(answer["storiesPreview"])?.takeIf { it.owner.ownerId == accountId }
        val added = (answer["stories"] as? JsonArray).orEmpty().mapNotNull(StoryParser::story)
            .filter { it.owner.ownerId == accountId }
        if (own != null) applyFeedPreview(own, inFeed = true)
        if (added.isNotEmpty()) _state.update { current ->
            val stories = (added + current.stories[accountId].orEmpty()).distinctBy { it.id }.sortedBy { it.time }
            current.copy(stories = current.stories + (accountId to stories))
        }
        _archiveRevision.update { it + 1 }
        // A successful post stays successful even if the local cache or the follow-up read fails.
        scope.launch {
            surviving("published story refresh") {
                if (added.isNotEmpty()) rememberExclusions(added)
                persistFeed()
                loadPeers(listOf(accountId), force = true)
            }
        }
    }

    suspend fun delete(story: Story): Boolean {
        if (!story.owner.isUser || story.owner.ownerId != accountId) return false
        return try {
            source.delete(story.id)
            _archiveRevision.update { it + 1 }
            if (!story.expiredAt(System.currentTimeMillis())) removeLocally(story)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun requestOwners(owners: List<StoryOwner>, includeStories: Boolean): JsonObject =
        source.owners(owners, includeStories)

    private suspend fun loadOwners(owners: List<StoryOwner>, includeStories: Boolean) {
        val before = state.value
        val answer = requestOwners(owners, includeStories)
        val previews = (answer["storiesPreviews"] as? JsonArray)?.let(StoryParser::previews)?.associateBy { it.owner }
        val contents = (answer["peerStories"] as? JsonArray)?.let(StoryParser::peerStories)
        contents?.get(StoryOwner(accountId))?.takeIf { it.isNotEmpty() }?.let { rememberExclusions(it) }
        _state.update { current ->
            val feed = current.feed.toMutableMap()
            val peerRings = current.peers.toMutableMap()
            val stories = current.stories.toMutableMap()
            for (owner in owners) {
                val id = owner.ownerId
                if (current.feed[id] != before.feed[id] || current.peers[id] != before.peers[id]) continue
                val ring = previews?.get(owner)?.takeUnless { it.isEmpty }
                if (previews != null) {
                    if (ring == null) {
                        feed.remove(id)
                        peerRings.remove(id)
                    } else {
                        peerRings[id] = ring
                        if (id in feed) feed[id] = ring
                    }
                }
                if (current.stories[id] == before.stories[id]) {
                    if (contents != null) stories[id] = contents[owner].orEmpty().filter { it.owner == owner }
                    else if (previews != null && ring == null) stories.remove(id)
                }
            }
            current.copy(feed = feed, peers = peerRings, stories = stories)
        }
        persistFeed()
    }

    private fun applyFeedPreview(preview: StoryPreview, inFeed: Boolean) {
        val id = preview.owner.ownerId
        _state.update { current ->
            when {
                preview.isEmpty || id in current.hidden -> current.copy(
                    feed = current.feed - id,
                    peers = current.peers - id,
                    stories = current.stories - id,
                )
                inFeed -> current.copy(feed = current.feed + (id to preview), peers = current.peers - id)
                else -> current.copy(peers = current.peers + (id to preview))
            }
        }
    }

    private fun markLocally(story: Story) {
        val id = story.owner.ownerId
        _state.update { current ->
            val position = current.stories[id]?.indexOfFirst { it.id == story.id } ?: -1
            fun moved(preview: StoryPreview?): StoryPreview? {
                preview ?: return null
                val read = maxOf(preview.readCount, position + 1)
                return preview.copy(readCount = read.coerceAtMost(preview.totalCount))
            }
            current.copy(
                feed = moved(current.feed[id])?.let { current.feed + (id to it) } ?: current.feed,
                peers = moved(current.peers[id])?.let { current.peers + (id to it) } ?: current.peers,
            )
        }
        scope.launch { persistFeed() }
    }

    internal suspend fun ownStoryForEdit(story: Story): Story {
        require(story.owner.isUser && story.owner.ownerId == ownId)
        val item = requireNotNull(storyItemById(story.owner, story.id))
        requireNotNull(item["settings"].intValue())
        val latest = requireNotNull(StoryParser.story(item))
        require(!latest.expiredAt(System.currentTimeMillis()))
        return latest
    }

    internal suspend fun editAudience(initial: Story, audience: StoryAudience, excluded: Set<Long>): Story {
        val latest = ownStoryForEdit(initial)
        val request = storyAudienceRequest(initial, latest, audience, excluded)
        if ("blacklistIds" in request) {
            require(config.value.blacklistEnabled && excluded.size <= config.value.maxBlacklistSize)
        }
        val answer = source.edit(request)
        val response = requireNotNull(StoryParser.story(answer["story"]))
        require(response.id == initial.id && response.owner == initial.owner)
        val effectiveExclusions = if ("blacklistIds" in request) excluded.toList() else latest.blacklistIds
        val edited = response.copy(blacklistIds = response.blacklistIds ?: effectiveExclusions)
        replace(edited)
        _archiveRevision.update { it + 1 }
        scope.launch { surviving("edited story exclusions refresh") { rememberExclusions(listOf(edited)) } }
        return edited
    }

    private fun replace(story: Story) {
        val id = story.owner.ownerId
        _state.update { current ->
            val list = current.stories[id] ?: return@update current
            current.copy(stories = current.stories + (id to list.map { if (it.id == story.id) story else it }))
        }
    }

    private suspend fun removeLocally(story: Story) {
        val id = story.owner.ownerId
        _state.update { current ->
            val left = current.stories[id].orEmpty().filter { it.id != story.id }
            fun shrink(preview: StoryPreview?): StoryPreview? = preview?.let {
                val total = (it.totalCount - 1).coerceAtLeast(0)
                it.copy(totalCount = total, readCount = it.readCount.coerceAtMost(total))
            }
            val feedRing = shrink(current.feed[id])
            val peerRing = shrink(current.peers[id])
            current.copy(
                stories = if (left.isEmpty()) current.stories - id else current.stories + (id to left),
                feed = if (feedRing == null || feedRing.isEmpty) current.feed - id else current.feed + (id to feedRing),
                peers = if (peerRing == null || peerRing.isEmpty) current.peers - id else current.peers + (id to peerRing),
            )
        }
        persistFeed()
    }

    private suspend fun persistFeed() = persistLock.withLock {
        database.syncState().put(accountId, FEED_KEY, StoryParser.previewsJson(_state.value.feed.values).toString())
    }

    private suspend fun persistHidden() = persistLock.withLock {
        val json = buildJsonArray { _state.value.hidden.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
        database.syncState().put(accountId, HIDDEN_KEY, json.toString())
    }

    companion object {
        private const val TAG = "KometStories"
        const val FEED_KEY = "stories_feed"
        const val HIDDEN_KEY = "stories_hidden"
        private const val EXCLUSIONS_KEY = "stories_publication_exclusions"
        private const val INITIAL_CURSOR = "0"
        private const val FEED_COUNT = 10
        private const val PEER_CHUNK = 30

        /** MAX's like: the heart, as an emoji reaction. */
        val LIKE = StoryReaction("❤️")
    }
}
