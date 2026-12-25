package pw.komet.app.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val ACCOUNT_A = 100L
private const val ACCOUNT_B = 200L

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class KometDatabaseTest {
    private lateinit var database: KometDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KometDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun chat(
        accountId: Long,
        id: Long,
        lastEventTime: Long = 0L,
        favIndex: Int = 0,
        hidden: Boolean = false,
        archived: Boolean = false,
    ) = ChatEntity(
        accountId = accountId,
        id = id,
        type = "DIALOG",
        title = "chat-$id",
        iconUrl = null,
        lastEventTime = lastEventTime,
        lastMessageTime = lastEventTime,
        unreadCount = 0,
        favIndex = favIndex,
        dontDisturbUntil = 0L,
        status = null,
        hidden = hidden,
        archived = archived,
        payload = "{}",
        cachedAt = 0L,
    )

    private fun message(accountId: Long, chatId: Long, id: String, time: Long) = MessageEntity(
        accountId = accountId,
        id = id,
        chatId = chatId,
        senderId = 1L,
        time = time,
        text = "m$id",
        status = null,
        deleted = false,
        payload = "{}",
    )

    private fun contact(accountId: Long, id: Long, name: String, saved: Boolean) = ContactEntity(
        accountId = accountId,
        id = id,
        name = name,
        phone = "+7000$id",
        avatarUrl = null,
        verified = false,
        saved = saved,
        seenRecently = false,
        updateTime = 0L,
        payload = null,
    )

    @Test
    fun chatsAreOrderedPinnedFirstThenByLastEvent() = runTest {
        database.chats().upsert(
            listOf(
                chat(ACCOUNT_A, 1, lastEventTime = 900),
                chat(ACCOUNT_A, 2, lastEventTime = 100, favIndex = 2),
                chat(ACCOUNT_A, 3, lastEventTime = 50, favIndex = 1),
                chat(ACCOUNT_A, 4, lastEventTime = 950),
            ),
        )

        assertEquals(listOf(3L, 2L, 4L, 1L), database.chats().chats(ACCOUNT_A).map { it.id })
    }

    @Test
    fun hiddenAndArchivedChatsAreBothKeptOutOfTheList() = runTest {
        database.chats().upsert(
            listOf(
                chat(ACCOUNT_A, 1),
                chat(ACCOUNT_A, 2, hidden = true),
                chat(ACCOUNT_A, 3, archived = true),
            ),
        )

        assertEquals(listOf(1L), database.chats().chats(ACCOUNT_A).map { it.id })
        assertEquals(3, database.chats().count(ACCOUNT_A))
        assertEquals(listOf(3L), database.chats().archivedIds(ACCOUNT_A))
    }

    @Test
    fun theSameChatIdInTwoAccountsStaysSeparate() = runTest {
        database.chats().upsert(listOf(chat(ACCOUNT_A, 7), chat(ACCOUNT_B, 7)))
        database.messages().upsert(
            listOf(message(ACCOUNT_A, 7, "m1", 10), message(ACCOUNT_B, 7, "m1", 20)),
        )

        assertEquals(1, database.chats().chats(ACCOUNT_A).size)
        assertEquals(1, database.chats().chats(ACCOUNT_B).size)
        assertEquals(10L, database.messages().latest(ACCOUNT_A, 7, 10).single().time)
        assertEquals(20L, database.messages().latest(ACCOUNT_B, 7, 10).single().time)
    }

    @Test
    fun reinsertingTheSameRowsUpdatesInsteadOfDuplicating() = runTest {
        database.chats().upsert(listOf(chat(ACCOUNT_A, 1, lastEventTime = 10)))
        database.chats().upsert(listOf(chat(ACCOUNT_A, 1, lastEventTime = 20)))
        database.messages().upsert(listOf(message(ACCOUNT_A, 1, "m1", 10)))
        database.messages().upsert(listOf(message(ACCOUNT_A, 1, "m1", 10)))

        assertEquals(1, database.chats().count(ACCOUNT_A))
        assertEquals(20L, database.chats().chat(ACCOUNT_A, 1)!!.lastEventTime)
        assertEquals(1, database.messages().count(ACCOUNT_A, 1))
    }

    @Test
    fun upsertWithParticipantsReplacesThePreviousParticipantSet() = runTest {
        val chat = chat(ACCOUNT_A, 1)
        database.chats().upsertWithParticipants(
            ACCOUNT_A,
            listOf(chat),
            listOf(
                ChatParticipantEntity(ACCOUNT_A, 1, 10, readMark = 5, admin = false, owner = true),
                ChatParticipantEntity(ACCOUNT_A, 1, 11, readMark = 0, admin = false, owner = false),
            ),
        )
        database.chats().upsertWithParticipants(
            ACCOUNT_A,
            listOf(chat),
            listOf(ChatParticipantEntity(ACCOUNT_A, 1, 10, readMark = 9, admin = true, owner = true)),
        )

        val participants = database.chats().participants(ACCOUNT_A, 1)
        assertEquals(1, participants.size)
        assertEquals(9L, participants.single().readMark)
        assertTrue(participants.single().admin)
    }

    @Test
    fun historyPagesBackwardsWithoutTheTwoHundredRowCap() = runTest {
        database.messages().upsert(
            (1..500).map { message(ACCOUNT_A, 1, "m%03d".format(it), it.toLong()) },
        )

        val first = database.messages().latest(ACCOUNT_A, 1, 50)
        val older = database.messages().before(ACCOUNT_A, 1, first.last().time, 50)

        assertEquals(500, database.messages().count(ACCOUNT_A, 1))
        assertEquals(500L, first.first().time)
        assertEquals(451L, first.last().time)
        assertEquals(450L, older.first().time)
    }

    /** A jump widens the rendered window to this depth, so it has to match [latest]. */
    @Test
    fun depthMatchesThePositionThePagingQueryWouldGiveTheRow() = runTest {
        database.messages().upsert(
            (1..300).map { message(ACCOUNT_A, 1, "m%03d".format(it), it.toLong()) },
        )
        val page = database.messages().latest(ACCOUNT_A, 1, 300)

        page.forEachIndexed { index, row ->
            assertEquals(index + 1, database.messages().depthOf(ACCOUNT_A, 1, row.time, row.id))
        }
    }

    @Test
    fun rowsSharingATimeAreCountedInTheOrderTheyArePaged() = runTest {
        database.messages().upsert(
            listOf(
                message(ACCOUNT_A, 1, "m1", 5),
                message(ACCOUNT_A, 1, "m2", 5),
                message(ACCOUNT_A, 1, "m3", 5),
            ),
        )

        assertEquals(listOf("m3", "m2", "m1"), database.messages().latest(ACCOUNT_A, 1, 10).map { it.id })
        assertEquals(1, database.messages().depthOf(ACCOUNT_A, 1, 5, "m3"))
        assertEquals(3, database.messages().depthOf(ACCOUNT_A, 1, 5, "m1"))
    }

    @Test
    fun theOldestStoredTimeIsWhereTheNextHistoryPageStarts() = runTest {
        database.messages().upsert(
            listOf(message(ACCOUNT_A, 1, "m1", 40), message(ACCOUNT_A, 1, "m2", 12)),
        )

        assertEquals(12L, database.messages().oldestTime(ACCOUNT_A, 1))
        assertNull(database.messages().oldestTime(ACCOUNT_A, 999))
    }

    @Test
    fun deletedMessagesDropOutOfQueriesButKeepTheirRow() = runTest {
        database.messages().upsert(
            listOf(message(ACCOUNT_A, 1, "m1", 1), message(ACCOUNT_A, 1, "m2", 2)),
        )
        database.messages().markDeleted(ACCOUNT_A, listOf("m2"))

        assertEquals(listOf("m1"), database.messages().latest(ACCOUNT_A, 1, 10).map { it.id })
    }

    @Test
    fun addressBookOnlyObservesSavedContactsSortedByName() = runTest {
        database.contacts().upsert(
            listOf(
                contact(ACCOUNT_A, 1, "Борис", saved = true),
                contact(ACCOUNT_A, 2, "Анна", saved = true),
                contact(ACCOUNT_A, 3, "Resolved peer", saved = false),
            ),
        )

        val book = database.contacts().observeAddressBook(ACCOUNT_A).first()

        assertEquals(listOf("Анна", "Борис"), book.map { it.name })
        assertEquals(3, database.contacts().all(ACCOUNT_A).size)
    }

    @Test
    fun outboxSurvivesUntilItIsExplicitlyCleared() = runTest {
        database.outbox().upsert(
            OutboxEntity(
                accountId = ACCOUNT_A,
                cid = -1,
                chatId = 1,
                text = "hi",
                createdAt = 1,
                attempts = 0,
                failed = false,
                replyToId = null,
                elements = null,
                attachments = null,
            ),
        )
        database.outbox().recordAttempt(ACCOUNT_A, cid = -1, failed = true)

        val pending = database.outbox().pending(ACCOUNT_A).single()
        assertEquals(1, pending.attempts)
        assertTrue(pending.failed)

        database.outbox().delete(ACCOUNT_A, -1)
        assertTrue(database.outbox().pending(ACCOUNT_A).isEmpty())
    }

    @Test
    fun eraseAccountLeavesTheOtherAccountUntouched() = runTest {
        database.accounts().upsert(AccountEntity(ACCOUNT_A, null, "A", null, 0))
        database.accounts().upsert(AccountEntity(ACCOUNT_B, null, "B", null, 0))
        database.chats().upsert(listOf(chat(ACCOUNT_A, 1), chat(ACCOUNT_B, 1)))
        database.messages().upsert(
            listOf(message(ACCOUNT_A, 1, "m1", 1), message(ACCOUNT_B, 1, "m1", 1)),
        )
        database.contacts().upsert(
            listOf(contact(ACCOUNT_A, 5, "A peer", true), contact(ACCOUNT_B, 5, "B peer", true)),
        )
        database.drafts().upsert(DraftEntity(ACCOUNT_A, 1, "draft", 0))
        database.syncState().put(ACCOUNT_A, SyncKeys.CHAT_MARKER, "42")

        database.eraseAccount(ACCOUNT_A)

        assertNull(database.accounts().account(ACCOUNT_A))
        assertEquals(0, database.chats().count(ACCOUNT_A))
        assertEquals(0, database.messages().count(ACCOUNT_A, 1))
        assertTrue(database.contacts().all(ACCOUNT_A).isEmpty())
        assertNull(database.drafts().draft(ACCOUNT_A, 1))
        assertNull(database.syncState().value(ACCOUNT_A, SyncKeys.CHAT_MARKER))

        assertEquals("B", database.accounts().account(ACCOUNT_B)?.name)
        assertEquals(1, database.chats().count(ACCOUNT_B))
        assertEquals(1, database.messages().count(ACCOUNT_B, 1))
        assertEquals(1, database.contacts().all(ACCOUNT_B).size)
    }

    @Test
    fun syncStateStoresPerAccountCursors() = runTest {
        database.syncState().put(ACCOUNT_A, SyncKeys.CHAT_MARKER, "10")
        database.syncState().put(ACCOUNT_B, SyncKeys.CHAT_MARKER, "20")
        database.syncState().put(ACCOUNT_A, SyncKeys.CHAT_MARKER, "11")

        assertEquals("11", database.syncState().value(ACCOUNT_A, SyncKeys.CHAT_MARKER))
        assertEquals("20", database.syncState().value(ACCOUNT_B, SyncKeys.CHAT_MARKER))
    }
}
