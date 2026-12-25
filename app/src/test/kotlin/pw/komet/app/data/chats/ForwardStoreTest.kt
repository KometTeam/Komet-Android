package pw.komet.app.data.chats

import pw.komet.app.testing.unused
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.data.contacts.ContactRepository

private const val ACCOUNT = 1000L
private const val SOURCE = 5L
private const val TARGET = 7L

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ForwardStoreTest {
    private lateinit var database: KometDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var chats: ChatRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KometDatabase::class.java,
        ).allowMainThreadQueries().build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        chats = ChatRepository(scope, ACCOUNT, ContactRepository(scope, ACCOUNT, database, source = unused()), database, source = unused(), readMarks = unused())
    }

    @After
    fun tearDown() = runBlocking {
        scope.coroutineContext.job.cancelAndJoin()
        database.close()
    }

    private fun answer(id: String) = ContentMessagePayload(
        id = JsonPrimitive(id),
        sender = JsonPrimitive(ACCOUNT),
        time = JsonPrimitive(1_000L),
        text = "forwarded",
    )

    private fun repository(sender: ForwardSender) =
        MessageActionRepository(scope, ACCOUNT, database, chats, sender, source = unused())

    /**
     * The sender gets its own message in the answer, not as a push. Dropping it left the
     * forward invisible until the chat was reopened.
     */
    @Test
    fun theMessageTheServerReturnsIsStoredRightAway() = runTest {
        val repository = repository { _, _, messageId -> answer("m$messageId") }

        val error = repository.forward(TARGET, SOURCE, listOf(42L))

        assertNull(error)
        assertNotNull(database.messages().byId(ACCOUNT, "m42"))
        assertEquals(TARGET, database.messages().byId(ACCOUNT, "m42")?.chatId)
    }

    @Test
    fun everyForwardedMessageIsStored() = runTest {
        val repository = repository { _, _, messageId -> answer("m$messageId") }

        repository.forward(TARGET, SOURCE, listOf(1L, 2L, 3L))

        assertEquals(3, database.messages().count(ACCOUNT, TARGET))
    }

    @Test
    fun aRefusedForwardIsReportedAndStoresNothing() = runTest {
        val repository = repository { _, _, _ -> null }

        val error = repository.forward(TARGET, SOURCE, listOf(42L))

        assertNotNull(error)
        assertEquals(0, database.messages().count(ACCOUNT, TARGET))
    }

    /**
     * A refusal stops the forward where it is: what went through stays, nothing after it goes, and
     * the count of what went lets a retry go on from there instead of sending everything again.
     */
    @Test
    fun aRefusalStopsTheForwardAndARetryGoesOnFromThere() = runTest {
        var refuse = true
        val asked = mutableListOf<Long>()
        val repository = repository { _, _, messageId ->
            asked += messageId
            if (messageId == 2L && refuse) null else answer("m$messageId")
        }
        var sent = 0

        val error = repository.forward(TARGET, SOURCE, listOf(1L, 2L, 3L)) { sent = it }

        assertNotNull(error)
        assertEquals(1, sent)
        assertNotNull(database.messages().byId(ACCOUNT, "m1"))
        assertNull(database.messages().byId(ACCOUNT, "m3"))

        refuse = false
        val retry = repository.forward(TARGET, SOURCE, listOf(1L, 2L, 3L).drop(sent))

        assertNull(retry)
        assertEquals(listOf(1L, 2L, 2L, 3L), asked)
        assertNotNull(database.messages().byId(ACCOUNT, "m3"))
    }
}
