package pw.komet.app.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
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
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.backend.protocol.ChatPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.core.storage.CachedChatsSnapshot
import pw.komet.app.core.storage.CachedContactRef
import pw.komet.app.core.storage.ChatCache
import java.io.File

private const val ACCOUNT = 100L

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class JsonCacheMigrationTest {
    private lateinit var database: KometDatabase
    private lateinit var cache: ChatCache

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KometDatabase::class.java,
        ).allowMainThreadQueries().build()
        cacheRoot().deleteRecursively()
        cache = ChatCache(cacheRoot())
    }

    @After
    fun tearDown() {
        cacheRoot().deleteRecursively()
        database.close()
    }

    private fun cacheRoot(): File =
        File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "chatcache")

    private fun accountDir(): File = File(cacheRoot(), ACCOUNT.toString()).apply { mkdirs() }

    private fun writeChats(snapshot: CachedChatsSnapshot) {
        File(accountDir(), "chats.json")
            .writeText(ProtocolJson.encodeToString(CachedChatsSnapshot.serializer(), snapshot))
    }

    private fun writeMessages(chatId: Long, rows: List<ContentMessagePayload>) {
        val dir = File(accountDir(), "messages").apply { mkdirs() }
        File(dir, "$chatId.json").writeText(
            ProtocolJson.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(ContentMessagePayload.serializer()),
                rows,
            ),
        )
    }

    private fun writeContacts(contacts: List<CachedContactRef>) {
        val array = org.json.JSONArray()
        contacts.forEach {
            array.put(
                org.json.JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("verified", it.verified)
                    .put("avatarUrl", it.avatarUrl.orEmpty())
                    .put("saved", it.saved),
            )
        }
        File(accountDir(), "contacts.json").writeText(array.toString())
    }

    @Test
    fun importsChatsMessagesContactsAndFoldersThenDropsTheFiles() = runTest {
        val chat = ChatPayload(
            id = JsonPrimitive(7L),
            type = "DIALOG",
            title = "Peer",
            participants = mapOf("100" to JsonPrimitive(5L), "200" to JsonPrimitive(3L)),
            lastEventTime = JsonPrimitive(1_000L),
            newMessages = JsonPrimitive(2),
        )
        writeChats(
            CachedChatsSnapshot(
                chats = listOf(chat),
                config = mapOf("7" to ChatConfigPayload(favIndex = JsonPrimitive(3))),
                folders = listOf(ChatFolderPayload(id = JsonPrimitive("f1"), title = "Work")),
                foldersOrder = listOf("f1"),
            ),
        )
        writeMessages(
            7L,
            listOf(
                ContentMessagePayload(
                    id = JsonPrimitive("m1"),
                    sender = JsonPrimitive(200L),
                    time = JsonPrimitive(900L),
                    text = "hello",
                ),
            ),
        )
        writeContacts(listOf(CachedContactRef(200L, "Peer", false, null, saved = true)))

        JsonCacheMigration(database, cache).run(ACCOUNT)

        val stored = database.chats().chats(ACCOUNT).single()
        assertEquals(7L, stored.id)
        assertEquals(3, stored.favIndex)
        assertEquals(2, stored.unreadCount)

        val participants = database.chats().participants(ACCOUNT, 7L).associate { it.participantId to it.readMark }
        assertEquals(mapOf(100L to 5L, 200L to 3L), participants)

        assertEquals("hello", database.messages().latest(ACCOUNT, 7L, 10).single().text)
        assertEquals("Peer", database.contacts().all(ACCOUNT).single().name)
        assertTrue(database.syncState().value(ACCOUNT, SyncKeys.FOLDERS)!!.contains("Work"))

        assertFalse(File(accountDir(), "chats.json").exists())
    }

    @Test
    fun runningTwiceDoesNotDuplicateRows() = runTest {
        writeChats(
            CachedChatsSnapshot(
                chats = listOf(ChatPayload(id = JsonPrimitive(7L), type = "DIALOG", title = "Peer")),
            ),
        )

        JsonCacheMigration(database, cache).run(ACCOUNT)
        JsonCacheMigration(database, cache).run(ACCOUNT)

        assertEquals(1, database.chats().count(ACCOUNT))
    }

    @Test
    fun anAccountWithoutAFileCacheIsLeftEmpty() = runTest {
        JsonCacheMigration(database, cache).run(ACCOUNT)

        assertEquals(0, database.chats().count(ACCOUNT))
        assertTrue(database.contacts().all(ACCOUNT).isEmpty())
    }

    @Test
    fun migratingOneAccountKeepsAnotherAccountsFiles() = runTest {
        val other = File(cacheRoot(), "999").apply { mkdirs() }
        File(other, "chats.json").writeText("{}")
        writeChats(CachedChatsSnapshot(chats = emptyList()))

        JsonCacheMigration(database, cache).run(ACCOUNT)

        assertTrue(File(other, "chats.json").exists())
    }
}
