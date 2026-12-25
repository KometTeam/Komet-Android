package pw.komet.app.data.chats

import pw.komet.app.testing.unused
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kolibri.sdk.ReactionCounter
import kolibri.sdk.ReactionInfo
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.backend.protocol.ReactionInfoPayload
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.data.contacts.ContactRepository

private const val ACCOUNT = 1000L
private const val CHAT = 7L

/** The repository over a source that answers as the SDK does. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class MessageActionSourceTest {
    private lateinit var database: KometDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var chats: ChatRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KometDatabase::class.java)
            .allowMainThreadQueries().build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        chats = ChatRepository(scope, ACCOUNT, ContactRepository(scope, ACCOUNT, database, source = unused()), database, source = unused(), readMarks = unused())
    }

    @After
    fun tearDown() = runBlocking {
        scope.coroutineContext.job.cancelAndJoin()
        database.close()
    }

    private fun message(id: Long, text: String) = ContentMessagePayload(
        id = JsonPrimitive(id.toString()),
        sender = JsonPrimitive(ACCOUNT),
        time = JsonPrimitive(1_000L + id),
        text = text,
    )

    private suspend fun stored(vararg ids: Long) {
        database.messages().upsert(ids.map { requireNotNull(ChatEntityMapper.toMessageEntity(message(it, "old"), ACCOUNT, CHAT)) })
    }

    private open class Fake : MessageActionSource {
        override suspend fun edit(chatId: Long, messageId: Long, text: String, elements: List<MessageElementPayload>): ContentMessagePayload? = null
        override suspend fun delete(chatId: Long, messageIds: List<Long>, forEveryone: Boolean): List<Long> = messageIds
        override suspend fun copy(chatId: Long, copy: MessageCopy): ContentMessagePayload? = null
        override suspend fun startBot(chatId: Long, startPayload: String?): ContentMessagePayload? = null
        override suspend fun react(chatId: Long, messageId: Long, emoji: String): ReactionInfoPayload? = null
        override suspend fun cancelReaction(chatId: Long, messageId: Long): ReactionInfoPayload? = null
        override suspend fun reactionAuthors(chatId: Long, messageId: Long): Map<Long, String> = emptyMap()
        override suspend fun callback(chatId: Long, messageId: Long, callbackId: String, payload: String?, type: String, row: Int, column: Int) = Unit
    }

    private fun repository(source: MessageActionSource) =
        MessageActionRepository(scope, ACCOUNT, database, chats, { _, _, _ -> null }, source)

    @Test
    fun onlyTheMessagesTheServerConfirmedAreDeleted() = runTest {
        stored(1, 2)
        val repository = repository(object : Fake() {
            override suspend fun delete(chatId: Long, messageIds: List<Long>, forEveryone: Boolean) = listOf(2L)
        })

        assertNull(repository.delete(CHAT, listOf("1", "2"), forEveryone = true))

        assertFalse(database.messages().byId(ACCOUNT, "1")!!.deleted)
        assertTrue(database.messages().byId(ACCOUNT, "2")!!.deleted)
    }

    @Test
    fun aDeleteNothingWasConfirmedForIsAFailure() = runTest {
        stored(1)
        val repository = repository(object : Fake() {
            override suspend fun delete(chatId: Long, messageIds: List<Long>, forEveryone: Boolean) = emptyList<Long>()
        })

        assertTrue(repository.delete(CHAT, listOf("1"), forEveryone = false) != null)
        assertFalse(database.messages().byId(ACCOUNT, "1")!!.deleted)
    }

    @Test
    fun theEditedMessageTheServerNamesIsStored() = runTest {
        stored(1)
        val repository = repository(object : Fake() {
            override suspend fun edit(chatId: Long, messageId: Long, text: String, elements: List<MessageElementPayload>) =
                message(messageId, "as the server keeps it")
        })

        assertNull(repository.edit(CHAT, "1", "typed"))

        val payload = ChatEntityMapper.toMessagePayload(database.messages().byId(ACCOUNT, "1")!!)
        assertEquals("as the server keeps it", payload.text)
    }

    @Test
    fun withoutAnAnswerTheEditIsAppliedLocally() = runTest {
        stored(1)
        assertNull(repository(Fake()).edit(CHAT, "1", "typed"))

        val payload = ChatEntityMapper.toMessagePayload(database.messages().byId(ACCOUNT, "1")!!)
        assertEquals("typed", payload.text)
        assertEquals("EDITED", payload.status)
    }

    @Test
    fun reactionsWithoutTheServersFormAreRebuiltFromTheTypedOnes() {
        val info = SdkMessageActions.reactions(
            ReactionInfo(yourReaction = "❤️", totalCount = "3", counters = listOf(ReactionCounter("❤️", "2"), ReactionCounter("👍", "1"))),
        )

        assertEquals("❤️", info.yourReaction)
        assertEquals(3, info.resolvedTotal)
        assertEquals(listOf("❤️" to 2, "👍" to 1), info.counters.map { it.reaction to it.resolvedCount })
    }

    @Test
    fun aButtonIsPressedByItsTypeAndPlaceAndAFailureIsNoPress() = runTest {
        var pressed: List<Any?> = emptyList()
        val repository = repository(object : Fake() {
            override suspend fun callback(chatId: Long, messageId: Long, callbackId: String, payload: String?, type: String, row: Int, column: Int) {
                pressed = listOf(callbackId, payload, type, row, column)
            }
        })

        assertEquals(ButtonPress.Pressed, repository.sendCallback(CHAT, "1", "kb", "p", type = "CHAT", row = 1, column = 2))
        assertEquals(listOf("kb", "p", "CHAT", 1, 2), pressed)

        val refusing = repository(object : Fake() {
            override suspend fun callback(chatId: Long, messageId: Long, callbackId: String, payload: String?, type: String, row: Int, column: Int) =
                throw pw.komet.app.backend.ApiException(pw.komet.app.backend.ApiError.Rejected("not_found"))
        })
        assertEquals(ButtonPress.Stale, refusing.sendCallback(CHAT, "1", "kb", null))
    }

    @Test
    fun aPressLostOnTheWayIsUnconfirmedAndTriedOnce() = runTest {
        var tries = 0
        val repository = repository(object : Fake() {
            override suspend fun callback(chatId: Long, messageId: Long, callbackId: String, payload: String?, type: String, row: Int, column: Int) {
                tries++
                throw pw.komet.app.backend.ApiException(pw.komet.app.backend.ApiError.NotConnected, unknownDelivery = true)
            }
        })

        assertEquals(ButtonPress.Unconfirmed, repository.sendCallback(CHAT, "1", "kb", null))
        assertEquals(1, tries)
        assertEquals(
            ButtonPress.Failed,
            ButtonPress.of(pw.komet.app.backend.ApiException(pw.komet.app.backend.ApiError.Server("no", "bot.error"))),
        )
        assertEquals(ButtonPress.Stale, ButtonPress.of(pw.komet.app.backend.ApiException(pw.komet.app.backend.ApiError.Rejected("configuration"))))
    }
}
