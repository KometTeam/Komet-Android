package pw.komet.app.data.chats

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.LoginConfigPayload
import pw.komet.app.backend.protocol.LoginResponse
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.data.contacts.ContactRepository
import pw.komet.app.testing.unused

private const val ACCOUNT = 1000L
private const val PEER = 2000L

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ServerArchiveTest {
    private lateinit var database: KometDatabase
    private lateinit var scope: CoroutineScope

    private class FakeArchive : ChatActionsSource by unused() {
        val archive = LinkedHashSet<Long>()
        val calls = ArrayList<Pair<List<Long>, Boolean>>()
        var refuse = false

        override suspend fun setArchived(chatIds: Collection<Long>, archived: Boolean): ArchiveChange? {
            calls += chatIds.toList() to archived
            if (refuse) throw ApiException(ApiError.Rejected("nope"))
            val changed = if (archived) archive.addAll(chatIds) else archive.removeAll(chatIds.toSet())
            return if (changed) ArchiveChange(folder(archive), listOf(ALL_CHATS_FOLDER_ID, ARCHIVE_FOLDER_ID)) else null
        }
    }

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

    private fun chat(id: Long) = ChatPayload(
        id = JsonPrimitive(id),
        type = "DIALOG",
        title = "Chat $id",
        participants = mapOf(ACCOUNT.toString() to JsonPrimitive(0L), PEER.toString() to JsonPrimitive(0L)),
        lastEventTime = JsonPrimitive(id),
    )

    private suspend fun archived() = database.chats().archivedIds(ACCOUNT).toSet()

    @Test
    fun actionsStoreServerReceiptsAndRememberDismissalForOneChat() = runTest {
        val contacts = ContactRepository(scope, ACCOUNT, database, source = unused())
        val chats = ChatRepository(scope, ACCOUNT, contacts, database, source = unused(), readMarks = unused())
        val source = object : ChatActionsSource by unused() {
            var dismissed: Long? = null

            override suspend fun setMuted(chatId: Long, request: MuteRequest): Long {
                assertEquals(MuteDuration.Hour.request(true), request)
                return 1_900_000_123_456L
            }

            override suspend fun markUnread(chatId: Long): Int {
                if (chatId == 8L) throw ApiException(ApiError.NotConnected)
                return 0
            }

            override suspend fun hideNonContactBar(chatId: Long) {
                dismissed = chatId
            }
        }
        val actions = ChatActionsRepository(ACCOUNT, database, chats, source)
        chats.applyLoginSnapshot(LoginResponse(chats = listOf(chat(7), chat(8))))
        assertEquals(0, actions.setMuted(listOf(7), true, MuteDuration.Hour))
        assertEquals(1, actions.markUnread(listOf(7, 8)))
        val row = database.chats().chat(ACCOUNT, 7)!!
        assertEquals(1_900_000_123_456L, row.dontDisturbUntil)
        assertTrue(ChatEntityMapper.toPayload(row).markedAsUnread)
        assertFalse(ChatEntityMapper.toPayload(database.chats().chat(ACCOUNT, 8)!!).markedAsUnread)
        actions.hideNonContactBar(7)
        assertEquals(7L, source.dismissed)
        val reopened = ChatActionsRepository(ACCOUNT, database, chats, source)
        assertTrue(reopened.nonContactBarHidden(7))
        assertFalse(reopened.nonContactBarHidden(8))
        assertFalse(ChatActionsRepository(PEER, database, chats, source).nonContactBarHidden(7))
    }

    @Test
    fun theLocalArchiveMovesToTheServerAndTheServersFolderIsTheArchiveFromThen() = runTest {
        val contacts = ContactRepository(scope, ACCOUNT, database, source = unused())
        val chats = ChatRepository(scope, ACCOUNT, contacts, database, source = unused(), readMarks = unused())
        val source = FakeArchive()
        val actions = ChatActionsRepository(ACCOUNT, database, chats, source)
        chats.applyLoginSnapshot(LoginResponse(chats = listOf(chat(7), chat(8), chat(9)), config = LoginConfigPayload()))
        database.chats().setArchived(ACCOUNT, listOf(7L), true)

        assertNull(actions.moveArchiveToServer())
        assertEquals(listOf(listOf(7L) to true), source.calls)
        assertTrue(chats.archiveOnServer)
        assertEquals(setOf(7L), archived())
        assertEquals(listOf(ALL_CHATS_FOLDER_ID, ARCHIVE_FOLDER_ID), chats.folderOrder())

        assertNull(actions.moveArchiveToServer())
        assertEquals(1, source.calls.size)

        assertNull(actions.setArchived(listOf(8L), true))
        assertEquals(setOf(7L, 8L), archived())

        source.refuse = true
        assertNotNull(actions.setArchived(listOf(9L), true))
        assertEquals(setOf(7L, 8L), archived())
        source.refuse = false

        source.archive.apply { clear(); addAll(listOf(8L, 10L)) }
        chats.replaceFolder(folder(source.archive))
        assertEquals(setOf(8L), archived())

        chats.storeCreated(chat(10))
        assertEquals(setOf(8L, 10L), archived())

        assertNull(actions.setArchived(listOf(8L), false))
        assertEquals(setOf(10L), archived())
    }

    @Test
    fun aFailedMoveKeepsTheLocalArchiveAndIsTriedAgain() = runTest {
        val contacts = ContactRepository(scope, ACCOUNT, database, source = unused())
        val chats = ChatRepository(scope, ACCOUNT, contacts, database, source = unused(), readMarks = unused())
        val source = FakeArchive().apply { refuse = true }
        val actions = ChatActionsRepository(ACCOUNT, database, chats, source)
        chats.applyLoginSnapshot(LoginResponse(chats = listOf(chat(7), chat(8)), config = LoginConfigPayload()))
        database.chats().setArchived(ACCOUNT, listOf(7L), true)

        assertNotNull(actions.moveArchiveToServer())
        chats.replaceFolder(folder(emptyList()))
        assertEquals(setOf(7L), archived())

        source.refuse = false
        assertNull(actions.moveArchiveToServer())
        assertEquals(setOf(7L), archived())
    }

    private companion object {
        fun folder(ids: Collection<Long>) = ChatFolderPayload(
            id = JsonPrimitive(ARCHIVE_FOLDER_ID),
            title = ARCHIVE_FOLDER_ID,
            include = ids.map(::JsonPrimitive),
            options = listOf(0, 1, 2, 3, 5, 6).map(::JsonPrimitive),
        )
    }
}
