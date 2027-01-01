package pw.komet.app.data.chats

import pw.komet.app.testing.unused
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import pw.komet.app.backend.protocol.MessageElementPayload
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.protocol.ChatConfigPayload
import pw.komet.app.backend.protocol.ChatInfoPayload
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContactPayload
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.LoginConfigPayload
import pw.komet.app.backend.protocol.LoginResponse
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.database.SyncKeys
import pw.komet.app.data.contacts.ContactRepository
import pw.komet.app.data.contacts.ContactSource

private const val ACCOUNT = 1000L
private const val PEER = 2000L

/**
 * Runs against a real database with [pw.komet.app.backend.Api] offline: every request
 * fails fast, which is exactly the cold-start-without-network path.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ChatRepositoryTest {
    private lateinit var database: KometDatabase
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KometDatabase::class.java,
        ).allowMainThreadQueries().build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() = runBlocking {
        scope.coroutineContext.job.cancelAndJoin()
        database.close()
    }

    private fun repository(source: ChatSource = unused()): ChatRepository {
        val contacts = ContactRepository(scope, ACCOUNT, database, source = unused())
        return ChatRepository(scope, ACCOUNT, contacts, database, source = source, readMarks = unused())
    }

    private fun chat(id: Long, lastEventTime: Long, unread: Int = 0) = ChatPayload(
        id = JsonPrimitive(id),
        type = "DIALOG",
        title = "Chat $id",
        participants = mapOf(
            ACCOUNT.toString() to JsonPrimitive(0L),
            PEER.toString() to JsonPrimitive(0L),
        ),
        lastEventTime = JsonPrimitive(lastEventTime),
        newMessages = JsonPrimitive(unread),
    )

    private fun login(chats: List<ChatPayload>, config: Map<String, ChatConfigPayload> = emptyMap()) =
        LoginResponse(chats = chats, config = LoginConfigPayload(chats = config))

    /** [runTest] runs on virtual time, so waiting for real background work needs a real one. */
    private suspend fun <T : Any> await(block: suspend () -> T?): T =
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                var value = block()
                while (value == null) {
                    delay(20)
                    value = block()
                }
                value
            }
        }

    @Test
    fun stopCommitsBeforeDeletionAndOnlyASuccessfulStartResumesTheBot() = runTest {
        val chatId = ACCOUNT xor PEER
        val contacts = ContactRepository(scope, ACCOUNT, database, object : ContactSource by unused() {
            override suspend fun byIds(ids: List<Long>) = listOf(ContactPayload(id = JsonPrimitive(PEER), options = listOf("BOT")))
        })
        val chats = ChatRepository(scope, ACCOUNT, contacts, database, source = unused(), readMarks = unused())
        val message = ContentMessagePayload(id = JsonPrimitive(1L), time = JsonPrimitive(100L), sender = JsonPrimitive(ACCOUNT))
        chats.storeCreated(chat(chatId, 100L).copy(lastMessage = message))
        val calls = mutableListOf<String>()
        var refuseStop = true
        var refuseDelete = true
        val actions = ChatActionsRepository(ACCOUNT, database, chats, object : ChatActionsSource by unused() {
            override suspend fun stopBot(botId: Long) {
                assertEquals(PEER, botId)
                calls += "stop"
                if (refuseStop) error("refused")
            }

            override suspend fun delete(chat: ChatTarget, forAll: Boolean) {
                assertEquals(chatId, chat.chatId)
                assertFalse(forAll)
                assertTrue(chats.storedBot(chatId)?.suspended == true)
                calls += "delete"
                if (refuseDelete) error("refused")
            }
        })
        assertFalse(actions.stopBot(chatId, deleteChat = true))
        assertTrue(calls.isEmpty())
        contacts.profiles(listOf(PEER))
        assertFalse(actions.stopBot(chatId, deleteChat = true))
        assertEquals(listOf("stop"), calls)
        assertTrue(chats.storedBot(chatId)?.canStop == true)

        refuseStop = false
        chats.hold(listOf(chatId))
        assertFalse(actions.stopBot(chatId, deleteChat = true))
        chats.release(listOf(chatId))
        assertEquals(listOf("stop", "stop", "delete"), calls)
        await { chats.meta(chatId)?.bot?.takeIf { it.suspended } }

        var receipt: ContentMessagePayload? = null
        val messages = MessageActionRepository(scope, ACCOUNT, database, chats, unused(), object : MessageActionSource by unused() {
            override suspend fun startBot(chatId: Long, startPayload: String?) = receipt
        })
        assertTrue(messages.startBot(chatId, null) != null)
        assertTrue(chats.storedBot(chatId)?.suspended == true)
        receipt = message.copy(id = JsonPrimitive(2L))
        assertEquals(null, messages.startBot(chatId, null))
        assertTrue(chats.storedBot(chatId)?.canStop == true)
        await { chats.lastMessageOf(chatId)?.takeIf { it.resolvedId == "2" } }
        refuseDelete = false
        assertTrue(actions.stopBot(chatId, deleteChat = true))
        assertEquals(listOf("stop", "stop", "delete", "stop", "delete"), calls)
        assertEquals(null, database.chats().chat(ACCOUNT, chatId))
    }

    @Test
    fun aLoginSnapshotLandsInTheDatabase() = runTest {
        val repository = repository()

        repository.applyLoginSnapshot(login(listOf(chat(7, 100), chat(8, 200))))

        assertEquals(2, database.chats().count(ACCOUNT))
        assertEquals(listOf(8L, 7L), database.chats().chats(ACCOUNT).map { it.id })
        assertTrue(repository.loaded.value)
    }

    @Test
    fun localSearchMatchesSavedMessagesByTheDisplayedName() = runTest {
        val chats = repository()
        val saved = chat(0L, 100L).copy(participants = mapOf(ACCOUNT.toString() to JsonPrimitive(0L)))
        val group = chat(-7L, 200L).copy(type = "CHAT", title = "Team")
        chats.applyLoginSnapshot(login(listOf(saved, group)))
        await { chats.chats.value.takeIf { it.size == 2 } }

        assertEquals(0L, chats.searchLocal("избр", "Избранное").single().id)
        assertEquals(0L, chats.searchLocal(" SAVED ", "Saved messages").single().id)
        assertEquals(-7L, chats.searchLocal("team", "Saved messages").single().id)
        assertTrue(chats.searchLocal("Chat 0", "Saved messages").isEmpty())
    }

    @Test
    fun undoHidesOnlyThePreviewAndKeepsTheDeleteTargetInBothLists() = runTest {
        val chats = repository()
        val group = chat(-7, 100).copy(type = "CHAT", owner = JsonPrimitive(ACCOUNT))
        val channel = chat(-8, 200).copy(type = "CHANNEL", owner = JsonPrimitive(ACCOUNT))
        chats.storeCreated(group)
        chats.storeCreated(channel)
        database.chats().setArchived(ACCOUNT, listOf(-8L), true)
        await { chats.chats.value.singleOrNull()?.takeIf { it.id == -7L } }
        await { chats.archivedChats.value.singleOrNull()?.takeIf { it.id == -8L } }
        val ids = listOf(-7L, -8L)
        chats.hold(ids)
        await { true.takeIf { chats.chats.value.isEmpty() && chats.archivedChats.value.isEmpty() } }
        assertEquals(group, chats.payloadOf(-7L))
        assertEquals(channel, chats.payloadOf(-8L))
        val sent = mutableListOf<ChatTarget>()
        val actions = ChatActionsRepository(ACCOUNT, database, chats, object : ChatActionsSource by unused() {
            override suspend fun delete(chat: ChatTarget, forAll: Boolean) {
                sent += chat
            }
        })
        for (id in ids) assertTrue(actions.delete(id, forAll = true))
        chats.release(ids)
        assertEquals(listOf(ChatTarget(-7, "CHAT", true, 100), ChatTarget(-8, "CHANNEL", true, 200)), sent)
        assertEquals(0, database.chats().count(ACCOUNT))
    }

    @Test
    fun sparseCreationAndPhotoReceiptsKeepTheKindAndCreatorWithoutClaimingJoinedChats() = runTest {
        val chats = repository()
        val creation = ChatCreationRepository(chats, object : ChatCreationSource by unused() {
            override suspend fun create(
                kind: ChatCreationRepository.Kind,
                title: String,
                memberIds: List<Long>,
                clientId: Long,
            ) = ChatPayload(id = JsonPrimitive(-10L - kind.ordinal), title = title)
        })
        for (kind in ChatCreationRepository.Kind.entries) {
            val id = requireNotNull(creation.create(kind, "Team", emptyList()))
            fun verify(payload: ChatPayload) {
                assertEquals(kind.wire, payload.type)
                assertEquals(ACCOUNT, payload.resolvedOwner)
            }
            verify(ChatEntityMapper.toPayload(requireNotNull(database.chats().chat(ACCOUNT, id))))
            chats.storeCreated(ChatPayload(id = JsonPrimitive(id), baseIconUrl = "photo"))
            verify(ChatEntityMapper.toPayload(requireNotNull(database.chats().chat(ACCOUNT, id))))
        }
        chats.storeCreated(ChatPayload(id = JsonPrimitive(-99), type = "CHAT"))
        assertEquals(0L, ChatEntityMapper.toPayload(requireNotNull(database.chats().chat(ACCOUNT, -99))).resolvedOwner)
    }

    @Test
    fun aProfileRepairsMissingGroupIdentityAndDeletionResolvesAnOwnerlessChannel() = runTest {
        val lookups = mutableListOf<Long>()
        val chats = repository(object : ChatSource by unused() {
            override suspend fun info(id: Long): ChatInfoPayload {
                lookups += id
                val type = if (id == -7L) "CHAT" else "CHANNEL"
                return ChatInfoPayload(id = JsonPrimitive(id), type = type, owner = JsonPrimitive(ACCOUNT))
            }
        })
        chats.storeCreated(chat(-7, 100).copy(type = null))
        chats.storeCreated(chat(-8, 200).copy(type = "CHANNEL"))
        chats.chatInfo(-7)
        val repaired = ChatEntityMapper.toPayload(requireNotNull(database.chats().chat(ACCOUNT, -7)))
        assertEquals("CHAT", repaired.type)
        assertEquals(ACCOUNT, repaired.resolvedOwner)
        val sent = mutableListOf<ChatTarget>()
        val actions = ChatActionsRepository(ACCOUNT, database, chats, object : ChatActionsSource by unused() {
            override suspend fun delete(chat: ChatTarget, forAll: Boolean) {
                sent += chat
            }
        })
        assertTrue(actions.delete(-7, forAll = true))
        assertTrue(actions.delete(-8, forAll = true))
        assertEquals(listOf(-7L, -8L), lookups)
        assertEquals(listOf(ChatTarget(-7, "CHAT", true, 100), ChatTarget(-8, "CHANNEL", true, 200)), sent)
    }

    @Test
    fun refusedDeletesKeepTheChatWhenOwnershipIsUnknownTransferredOrForAnotherChat() = runTest {
        val chats = repository(object : ChatSource by unused() {
            override suspend fun info(id: Long) = when (id) {
                -7L -> ChatInfoPayload(id = JsonPrimitive(id), type = "CHAT")
                -8L -> ChatInfoPayload(id = JsonPrimitive(-88), type = "CHANNEL", owner = JsonPrimitive(ACCOUNT))
                else -> error("Known ownership must not be queried again")
            }
        })
        chats.storeCreated(chat(-7, 100).copy(type = "CHAT"))
        chats.storeCreated(chat(-8, 200).copy(type = "CHANNEL"))
        chats.storeCreated(chat(-9, 300).copy(type = "CHAT", owner = JsonPrimitive(ACCOUNT)))
        chats.hold(listOf(-7L, -8L, -9L))
        chats.applyChatPush(ProtocolJson.parseToJsonElement(
            """{"chat":{"id":-9,"owner":$PEER}}""",
        ) as kotlinx.serialization.json.JsonObject)
        val actions = ChatActionsRepository(ACCOUNT, database, chats, unused())
        for (id in listOf(-7L, -8L, -9L)) assertFalse(actions.delete(id, forAll = true))
        chats.release(listOf(-7L, -8L, -9L))
        await { chats.chats.value.takeIf { it.size == 3 } }
        assertEquals(3, database.chats().count(ACCOUNT))
    }

    @Test
    fun observingAnArchivedChannelDoesNotReplaceItsOwnersRightsWithNull() = runTest {
        val repository = repository()
        val channel = chat(-7, 100).copy(type = "CHANNEL", owner = JsonPrimitive(ACCOUNT))
        val archived = requireNotNull(ChatEntityMapper.toEntity(channel, ACCOUNT, config = null, archived = true))
        database.chats().upsertWithParticipants(ACCOUNT, listOf(archived), emptyList())
        val admin = ChatAdminRepository(ACCOUNT, repository, unused())
        await { admin.rightsOf(-7L) }
        assertTrue(admin.rightsOf(-7L)?.isOwner == true)
        assertEquals(admin.rightsOf(-7L), admin.rightsFlow(-7L).first())
        assertEquals(admin.rightsOf(-7L), admin.commentRightsFlow(-7L).first())
    }

    @Test
    fun commentAuthorChecksChannelOwnershipOnlyWhenTheStoredChannelDoesNotSay() = runTest {
        val channel = chat(-7, 100).copy(type = "CHANNEL", status = "ACTIVE")
        var lookups = 0
        val repository = repository(object : ChatSource by unused() {
            override suspend fun chat(id: Long): ChatPayload {
                assertEquals(-7L, id)
                lookups++
                return channel.copy(owner = JsonPrimitive(ACCOUNT))
            }
        })
        val admin = ChatAdminRepository(ACCOUNT, repository, unused())
        assertTrue(admin.commentRightsFlow(-7L).first()?.isOwner == true)
        assertEquals(0, database.chats().count(ACCOUNT))
        repository.storeCreated(channel)
        await { admin.rightsOf(-7L) }
        assertTrue(admin.commentRightsFlow(-7L).first()?.isOwner == true)
        repository.storeCreated(channel.copy(owner = JsonPrimitive(PEER)))
        await { admin.rightsOf(-7L)?.takeIf { it.ownerId == PEER } }
        assertTrue(admin.commentRightsFlow(-7L).first()?.isOwner == false)
        assertEquals(2, lookups)
    }

    @Test
    fun repeatedLoginSnapshotsDoNotDuplicateRows() = runTest {
        val repository = repository()
        val payload = login(listOf(chat(7, 100), chat(8, 200)))

        repository.applyLoginSnapshot(payload)
        repository.applyLoginSnapshot(payload)
        repository.applyLoginSnapshot(payload)

        assertEquals(2, database.chats().count(ACCOUNT))
        assertEquals(2, database.chats().participants(ACCOUNT, 7L).size)
    }

    @Test
    fun aSnapshotThatDropsAParticipantReplacesTheOldSet() = runTest {
        val repository = repository()
        repository.applyLoginSnapshot(login(listOf(chat(7, 100))))

        val shrunk = chat(7, 200).copy(
            participants = mapOf(ACCOUNT.toString() to JsonPrimitive(9L)),
        )
        repository.applyLoginSnapshot(login(listOf(shrunk)))

        val participants = database.chats().participants(ACCOUNT, 7L)
        assertEquals(1, participants.size)
        assertEquals(9L, participants.single().readMark)
    }

    @Test
    fun hydrateReportsStoredChatsForAColdOfflineStart() = runTest {
        repository().applyLoginSnapshot(login(listOf(chat(7, 100))))

        val restarted = repository()
        assertTrue(restarted.hydrate())
        val visible = await { restarted.chats.value.takeIf { it.size == 1 } }
        assertEquals(listOf(7L), visible.map { it.id })
    }

    @Test
    fun hydrateReportsNothingForAnAccountWithoutStoredChats() = runTest {
        assertFalse(repository().hydrate())
    }

    @Test
    fun foldersSurviveARestartThroughSyncState() = runTest {
        val repository = repository()
        val folders = pw.komet.app.backend.protocol.ChatFoldersPayload(
            folders = listOf(
                pw.komet.app.backend.protocol.ChatFolderPayload(
                    id = JsonPrimitive("f1"),
                    title = "Work",
                    include = listOf(JsonPrimitive(7L)),
                ),
            ),
            foldersOrder = listOf(JsonPrimitive("f1")),
        )
        repository.applyLoginSnapshot(
            LoginResponse(
                chats = listOf(chat(7, 100)),
                config = LoginConfigPayload(chatFolders = folders),
            ),
        )

        assertTrue(database.syncState().value(ACCOUNT, SyncKeys.FOLDERS)!!.contains("Work"))

        val restarted = repository()
        restarted.hydrate()
        val restored = await { restarted.folders.value.takeIf { it.size >= 2 } }
        assertEquals(listOf(true, false), restored.map { it.isAllChats })
        assertEquals("Work", restored[1].title)
    }

    @Test
    fun aDroppedConnectionKeepsTheChatMarkerForALaterResume() = runTest {
        val repository = repository()

        repository.applyLoginSnapshot(
            LoginResponse(
                chats = listOf(chat(7, 100)),
                config = LoginConfigPayload(),
                chatMarker = 12345L,
            ),
        )

        assertEquals(
            "12345",
            await { database.syncState().value(ACCOUNT, SyncKeys.CHAT_MARKER) },
        )
    }

    @Test
    fun anIncomingMessageBumpsUnreadAndOrderWithoutAddingRows() = runTest {
        val repository = repository()
        repository.applyLoginSnapshot(login(listOf(chat(7, 100), chat(8, 200))))

        repository.applyIncomingMessage(
            7L,
            ContentMessagePayload(
                id = JsonPrimitive("m1"),
                sender = JsonPrimitive(PEER),
                time = JsonPrimitive(900L),
                text = "hi",
            ),
            incrementUnread = true,
        )

        val updated = await { database.chats().chat(ACCOUNT, 7L)?.takeIf { it.unreadCount > 0 } }
        assertEquals(1, updated.unreadCount)
        assertEquals(900L, updated.lastEventTime)
        assertEquals(2, database.chats().count(ACCOUNT))
    }

    private fun message(id: String, time: Long) = ContentMessagePayload(
        id = JsonPrimitive(id),
        sender = JsonPrimitive(ACCOUNT),
        time = JsonPrimitive(time),
        text = id,
    )

    @Test
    fun deletingAnotherMessageKeepsThePreviewAndTheLastOneClearsIt() = runTest {
        val repository = repository()
        val first = message("m1", 100)
        val last = message("m2", 200)
        repository.applyLoginSnapshot(login(listOf(chat(7, 200).copy(lastMessage = last))))
        database.messages().upsert(listOfNotNull(
            ChatEntityMapper.toMessageEntity(first, ACCOUNT, 7L),
            ChatEntityMapper.toMessageEntity(last, ACCOUNT, 7L),
        ))
        await { repository.lastMessageOf(7L) }

        database.messages().markDeleted(ACCOUNT, listOf("m1"))
        repository.messagesDeleted(7L, listOf("m1"))
        assertEquals("m2", ChatEntityMapper.toPayload(database.chats().chat(ACCOUNT, 7L)!!).lastMessage?.resolvedId)

        database.messages().markDeleted(ACCOUNT, listOf("m2"))
        repository.messagesDeleted(7L, listOf("m2"))
        val row = database.chats().chat(ACCOUNT, 7L)!!
        assertEquals(null, ChatEntityMapper.toPayload(row).lastMessage)
    }

    @Test
    fun deletingTheLastMessageFallsBackToTheOneBefore() = runTest {
        val repository = repository()
        val first = message("m1", 100)
        val last = message("m2", 200)
        repository.applyLoginSnapshot(login(listOf(chat(7, 200).copy(lastMessage = last))))
        database.messages().upsert(listOfNotNull(
            ChatEntityMapper.toMessageEntity(first, ACCOUNT, 7L),
            ChatEntityMapper.toMessageEntity(last, ACCOUNT, 7L),
        ))
        await { repository.lastMessageOf(7L) }

        database.messages().markDeleted(ACCOUNT, listOf("m2"))
        repository.messagesDeleted(7L, listOf("m2"))
        assertEquals("m1", ChatEntityMapper.toPayload(database.chats().chat(ACCOUNT, 7L)!!).lastMessage?.resolvedId)
    }

    @Test
    fun concurrentPushesForOneChatDoNotLoseUpdates() = runTest {
        val repository = repository()
        repository.applyLoginSnapshot(login(listOf(chat(7, 100))))

        repeat(20) { index ->
            repository.applyIncomingMessage(
                7L,
                ContentMessagePayload(
                    id = JsonPrimitive("m$index"),
                    sender = JsonPrimitive(PEER),
                    time = JsonPrimitive(200L + index),
                    text = "m$index",
                ),
                incrementUnread = true,
            )
        }

        val row = await { database.chats().chat(ACCOUNT, 7L)?.takeIf { it.unreadCount >= 20 } }
        assertEquals(20, row.unreadCount)
    }

    @Test
    fun aPinIsHiddenImmediatelyAndRestoredIfTheRequestIsCancelled() = runTest {
        val source = object : ChatSource by unused() {
            override suspend fun setPinVisible(chatId: Long, visible: Boolean): Boolean {
                assertTrue(ChatEntityMapper.toPayload(database.chats().chat(ACCOUNT, chatId)!!).hidePinnedMessage)
                throw CancellationException()
            }
        }
        val contacts = ContactRepository(scope, ACCOUNT, database, source = unused())
        val repository = ChatRepository(scope, ACCOUNT, contacts, database, source, readMarks = unused())
        repository.applyLoginSnapshot(login(listOf(chat(9, 100).copy(pinnedMessage = message("1", 100)))))
        try {
            repository.setPinVisible(9, 1, false)
            error("Expected cancellation")
        } catch (_: CancellationException) {
            assertFalse(ChatEntityMapper.toPayload(database.chats().chat(ACCOUNT, 9L)!!).hidePinnedMessage)
        }
    }

    @Test
    fun aNewPinInEitherKindOfPushReopensTheHiddenBar() = runTest {
        val repository = repository()
        val original = chat(9, 100).copy(type = "CHAT", hidePinnedMessage = true, pinnedMessage = message("1", 100))
        val control = ContentMessagePayload(
            attaches = listOf(ContentAttachmentPayload(type = "CONTROL", event = "pin", pinnedMessage = message("2", 200))),
        )
        assertFalse(repository.applyControl(original, control).hidePinnedMessage)
        repository.applyLoginSnapshot(login(listOf(original)))
        repository.applyChatPush(ProtocolJson.parseToJsonElement(
            """{"chat":{"id":9,"pinnedMessage":{"id":"3","time":300}}}""",
        ) as kotlinx.serialization.json.JsonObject)
        val updated = ChatEntityMapper.toPayload(database.chats().chat(ACCOUNT, 9L)!!)
        assertEquals("3", updated.pinnedMessage?.resolvedId)
        assertFalse(updated.hidePinnedMessage)
    }

    @Test
    fun markingAChatReadClearsItsUnreadCount() = runTest {
        val repository = repository()
        repository.applyLoginSnapshot(login(listOf(chat(7, 100, unread = 5).copy(markedAsUnread = true))))

        repository.markChatReadLocal(7L, 900L)

        val row = await { database.chats().chat(ACCOUNT, 7L)?.takeIf { it.unreadCount == 0 } }
        assertEquals(0, row.unreadCount)
        assertFalse(ChatEntityMapper.toPayload(row).markedAsUnread)
        assertEquals(
            900L,
            database.chats().participants(ACCOUNT, 7L).single { it.participantId == ACCOUNT }.readMark,
        )
    }

    @Test
    fun hiddenChatsAreStoredButKeptOutOfTheList() = runTest {
        val repository = repository()
        repository.applyLoginSnapshot(
            login(listOf(chat(7, 100), chat(8, 200).copy(status = "HIDDEN"))),
        )

        assertEquals(2, database.chats().count(ACCOUNT))
        assertEquals(listOf(7L), database.chats().chats(ACCOUNT).map { it.id })
    }

    /** Someone gave the group a picture or a new name: the control message changes the chat itself. */
    @Test
    fun aGroupsNewPictureAndTitleReachTheRow() {
        val repository = repository()
        val group = chat(9, 100).copy(type = "CHAT", title = "Old", baseIconUrl = "https://cdn/old.jpg")
        fun control(event: String, url: String? = null, title: String? = null) = ContentMessagePayload(
            attaches = listOf(ContentAttachmentPayload(type = "CONTROL", event = event, url = url, title = title)),
        )

        assertEquals("https://cdn/new.jpg", repository.applyControl(group, control("icon", url = "https://cdn/new.jpg")).baseIconUrl)
        assertEquals("New", repository.applyControl(group, control("title", title = "New")).title)
        assertEquals(group, repository.applyControl(group, control("icon")))
        assertEquals(group, repository.applyControl(group, ContentMessagePayload(text = "hi")))
    }

    @Test
    fun aMessageNamingTheAccountBecomesTheRowsLatestMention() {
        val repository = repository()
        val group = chat(9, 100).copy(type = "CHAT")
        fun message(id: Long, sender: Long, mentioned: Long) = ContentMessagePayload(
            id = JsonPrimitive(id),
            sender = JsonPrimitive(sender),
            text = "Name",
            elements = listOf(MessageElementPayload(type = "USER_MENTION", length = JsonPrimitive(4), entityId = JsonPrimitive(mentioned))),
        )

        assertEquals(JsonPrimitive(50L), repository.applyMention(group, message(50, PEER, ACCOUNT)).lastMentionMessageId)
        assertEquals(group, repository.applyMention(group, message(50, PEER, PEER)))
        assertEquals(group, repository.applyMention(group, message(50, ACCOUNT, ACCOUNT)))
    }

    /** A dialog opened from a link is not in the list: the name that comes a moment later still reaches it. */
    @Test
    fun aDialogOutsideTheListTakesItsPeersNameWhenItComes() = runTest {
        val contacts = ContactRepository(scope, ACCOUNT, database, source = unused())
        val repository = ChatRepository(scope, ACCOUNT, contacts, database, source = unused(), readMarks = unused())
        val dialogId = PEER xor ACCOUNT
        repository.rememberDialog(PEER, "", null)
        val titles = mutableListOf<String?>()
        val watching = launch(Dispatchers.Default) { repository.metaFlow(dialogId).collect { titles += it?.title } }

        await { titles.firstOrNull().let { if (titles.isEmpty()) null else true } }
        contacts.remember(PEER, "Anna", verified = false, avatarUrl = null)

        await { titles.lastOrNull()?.takeIf { it == "Anna" } }
        watching.cancel()
    }

    @Test
    fun aDialogNobodyRememberedIsNamedAfterItsPeer() = runTest {
        val contacts = ContactRepository(scope, ACCOUNT, database, source = unused())
        val repository = ChatRepository(scope, ACCOUNT, contacts, database, source = unused(), readMarks = unused())
        val dialogId = PEER xor ACCOUNT
        assertEquals(null, repository.meta(dialogId))
        repository.rememberSearchChat(dialogId, "DIALOG", "", null)

        contacts.remember(PEER, "Anna", verified = false, avatarUrl = null)

        assertEquals("Anna", repository.meta(dialogId)?.title)
        assertEquals(null, repository.meta(-dialogId))
    }

    /** NOTIF_CHAT as MAX's client reads it: a history cleared elsewhere, the chat deleted, a stale push. */
    @Test
    fun aChatPushClearsTheHistoryRemovesTheChatAndIgnoresAStaleOne() = runTest {
        val repository = repository()
        val first = message("m1", 100)
        val last = message("m2", 200)
        repository.applyLoginSnapshot(login(listOf(chat(7, 200).copy(lastMessage = last, created = JsonPrimitive(50)))))
        database.messages().upsert(listOfNotNull(
            ChatEntityMapper.toMessageEntity(first, ACCOUNT, 7L),
            ChatEntityMapper.toMessageEntity(last, ACCOUNT, 7L),
        ))
        await { repository.lastMessageOf(7L) }
        fun push(vararg fields: Pair<String, kotlinx.serialization.json.JsonElement>) = kotlinx.serialization.json.JsonObject(
            mapOf("chat" to kotlinx.serialization.json.JsonObject(mapOf("id" to JsonPrimitive(7)) + fields)),
        )

        repository.applyChatPush(push("created" to JsonPrimitive(10), "title" to JsonPrimitive("Stale")))
        assertEquals("Chat 7", ChatEntityMapper.toPayload(database.chats().chat(ACCOUNT, 7L)!!).title)

        repository.applyChatPush(push("title" to JsonPrimitive("Renamed"), "lastMessage" to ProtocolJson.encodeToJsonElement(ContentMessagePayload.serializer(), last)))
        assertEquals("Renamed", ChatEntityMapper.toPayload(database.chats().chat(ACCOUNT, 7L)!!).title)
        assertEquals(2, database.messages().latest(ACCOUNT, 7L, 10).size)

        repository.applyChatPush(push("created" to JsonPrimitive(201), "lastEventTime" to JsonPrimitive(200), "newMessages" to JsonPrimitive(0)))
        assertEquals(0, database.messages().latest(ACCOUNT, 7L, 10).size)
        assertEquals(null, ChatEntityMapper.toPayload(database.chats().chat(ACCOUNT, 7L)!!).lastMessage)

        repository.applyChatPush(push("status" to JsonPrimitive("REMOVED")))
        assertEquals(null, database.chats().chat(ACCOUNT, 7L))
    }
}
