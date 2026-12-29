package pw.komet.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

private const val CHAT_ORDER =
    "ORDER BY favIndex > 0 DESC, " +
        "CASE WHEN favIndex > 0 THEN favIndex ELSE 2147483647 END ASC, " +
        "lastEventTime DESC"

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats WHERE accountId = :accountId AND hidden = 0 AND archived = 0 $CHAT_ORDER")
    fun observeChats(accountId: Long): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE accountId = :accountId AND hidden = 0 AND archived = 0 $CHAT_ORDER")
    suspend fun chats(accountId: Long): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE accountId = :accountId AND archived = 1 $CHAT_ORDER")
    fun observeArchived(accountId: Long): Flow<List<ChatEntity>>

    @Query("UPDATE chats SET archived = :archived WHERE accountId = :accountId AND id IN (:ids)")
    suspend fun setArchived(accountId: Long, ids: List<Long>, archived: Boolean)

    /** The archive as the server's folder names it: [ids] in it, every other chat out. */
    @Query("UPDATE chats SET archived = CASE WHEN id IN (:ids) THEN 1 ELSE 0 END WHERE accountId = :accountId")
    suspend fun setArchiveMembership(accountId: Long, ids: List<Long>)

    @Query("UPDATE chats SET dontDisturbUntil = :value WHERE accountId = :accountId AND id IN (:ids)")
    suspend fun setDontDisturb(accountId: Long, ids: List<Long>, value: Long)

    @Query("UPDATE chats SET favIndex = :favIndex WHERE accountId = :accountId AND id = :id")
    suspend fun setFavIndex(accountId: Long, id: Long, favIndex: Int)

    @Query("UPDATE chats SET favIndex = 0 WHERE accountId = :accountId AND favIndex <> 0")
    suspend fun clearFavIndexes(accountId: Long)

    @Transaction
    suspend fun applyFavorites(accountId: Long, favorites: List<Long>) {
        clearFavIndexes(accountId)
        favorites.forEachIndexed { index, id -> setFavIndex(accountId, id, index + 1) }
    }

    @Query("DELETE FROM chats WHERE accountId = :accountId AND id = :id")
    suspend fun delete(accountId: Long, id: Long)

    /** Server rows carry no archive flag, so it has to be carried across an upsert. */
    @Query("SELECT id FROM chats WHERE accountId = :accountId AND archived = 1")
    suspend fun archivedIds(accountId: Long): List<Long>

    @Query("SELECT * FROM chats WHERE accountId = :accountId AND id = :chatId")
    suspend fun chat(accountId: Long, chatId: Long): ChatEntity?

    @Query("SELECT COUNT(*) FROM chats WHERE accountId = :accountId")
    suspend fun count(accountId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chats: List<ChatEntity>)

    @Query("SELECT * FROM chat_participants WHERE accountId = :accountId AND chatId = :chatId")
    suspend fun participants(accountId: Long, chatId: Long): List<ChatParticipantEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertParticipants(participants: List<ChatParticipantEntity>)

    @Query("DELETE FROM chat_participants WHERE accountId = :accountId AND chatId IN (:chatIds)")
    suspend fun deleteParticipants(accountId: Long, chatIds: List<Long>)

    @Query("DELETE FROM chat_participants WHERE accountId = :accountId")
    suspend fun clearParticipants(accountId: Long)

    @Transaction
    suspend fun upsertWithParticipants(
        accountId: Long,
        chats: List<ChatEntity>,
        participants: List<ChatParticipantEntity>,
    ) {
        if (chats.isEmpty()) return
        upsert(chats)
        deleteParticipants(accountId, chats.map { it.id })
        upsertParticipants(participants)
    }

    @Query("DELETE FROM chats WHERE accountId = :accountId")
    suspend fun clear(accountId: Long)
}

data class HistoryPosition(val chatId: Long, val newest: Long?, val newestId: String?, val cursor: String?)

@Dao
interface MessageDao {
    @Query(
        "SELECT c.id AS chatId, m.time AS newest, m.id AS newestId, s.value AS cursor FROM chats c " +
            "JOIN messages m ON m.accountId = c.accountId AND m.id = " +
            "(SELECT id FROM messages WHERE accountId = c.accountId AND chatId = c.id AND deleted = 0 " +
            "ORDER BY time DESC, id DESC LIMIT 1) " +
            "LEFT JOIN sync_state s ON s.accountId = c.accountId AND s.`key` = :prefix || c.id " +
            "WHERE c.accountId = :accountId AND c.id IN (:chatIds) AND c.hidden = 0",
    )
    suspend fun historyPositions(accountId: Long, chatIds: List<Long>, prefix: String): List<HistoryPosition>

    @Query("SELECT id FROM messages WHERE accountId = :accountId AND chatId = :chatId AND time = :time LIMIT 4096")
    suspend fun idsAt(accountId: Long, chatId: Long, time: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(messages: List<MessageEntity>)

    @Query(
        "SELECT * FROM messages WHERE accountId = :accountId AND chatId = :chatId " +
            "AND deleted = 0 ORDER BY time DESC, id DESC LIMIT :limit",
    )
    suspend fun latest(accountId: Long, chatId: Long, limit: Int): List<MessageEntity>

    @Query(
        "SELECT * FROM messages WHERE accountId = :accountId AND chatId = :chatId " +
            "AND deleted = 0 AND time >= :time ORDER BY time ASC, id ASC LIMIT 1",
    )
    suspend fun firstFrom(accountId: Long, chatId: Long, time: Long): MessageEntity?

    @Query(
        "SELECT * FROM messages WHERE accountId = :accountId AND chatId = :chatId " +
            "AND deleted = 0 AND time < :before ORDER BY time DESC, id DESC LIMIT :limit",
    )
    suspend fun before(accountId: Long, chatId: Long, before: Long, limit: Int): List<MessageEntity>

    @Query(
        "SELECT * FROM messages WHERE accountId = :accountId AND chatId = :chatId " +
            "AND deleted = 0 ORDER BY time DESC, id DESC LIMIT :limit",
    )
    fun observeLatest(accountId: Long, chatId: Long, limit: Int): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE accountId = :accountId AND id = :id")
    suspend fun byId(accountId: Long, id: String): MessageEntity?

    @Query("SELECT COUNT(*) FROM messages WHERE accountId = :accountId AND chatId = :chatId AND deleted = 0")
    suspend fun count(accountId: Long, chatId: Long): Int

    @Query(
        "SELECT MIN(time) FROM messages WHERE accountId = :accountId AND chatId = :chatId " +
            "AND deleted = 0",
    )
    suspend fun oldestTime(accountId: Long, chatId: Long): Long?

    @Query(
        "SELECT MAX(time) FROM messages WHERE accountId = :accountId AND chatId = :chatId " +
            "AND deleted = 0",
    )
    suspend fun newestTime(accountId: Long, chatId: Long): Long?

    /** How deep the row sits in the order [observeLatest] pages through. */
    @Query(
        "SELECT COUNT(*) FROM messages WHERE accountId = :accountId AND chatId = :chatId " +
            "AND deleted = 0 AND (time > :time OR (time = :time AND id >= :id))",
    )
    suspend fun depthOf(accountId: Long, chatId: Long, time: Long, id: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(messages: List<MessageEntity>)

    @Query("UPDATE messages SET deleted = 1 WHERE accountId = :accountId AND id IN (:ids)")
    suspend fun markDeleted(accountId: Long, ids: List<String>)

    @Query("DELETE FROM messages WHERE accountId = :accountId AND chatId = :chatId")
    suspend fun clearChat(accountId: Long, chatId: Long)

    @Query("DELETE FROM messages WHERE accountId = :accountId AND chatId = :chatId AND time <= :until")
    suspend fun clearChatUpTo(accountId: Long, chatId: Long, until: Long)

    @Query("DELETE FROM messages WHERE accountId = :accountId")
    suspend fun clear(accountId: Long)
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts WHERE accountId = :accountId")
    suspend fun all(accountId: Long): List<ContactEntity>

    @Query(
        "SELECT * FROM contacts WHERE accountId = :accountId AND saved = 1 " +
            "ORDER BY name COLLATE NOCASE ASC",
    )
    fun observeAddressBook(accountId: Long): Flow<List<ContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contacts: List<ContactEntity>)

    /**
     * Name and picture only, what a chat or a member list learns of someone; the phone, the
     * badge and whether they are saved stay as the address book wrote them. Answers the rows
     * changed: none means the person is not stored yet.
     */
    @Query(
        "UPDATE contacts SET name = :name, avatarUrl = COALESCE(:avatarUrl, avatarUrl), " +
            "verified = verified OR :verified WHERE accountId = :accountId AND id = :id",
    )
    suspend fun learn(accountId: Long, id: Long, name: String, verified: Boolean, avatarUrl: String?): Int

    @Query("SELECT id FROM contacts WHERE accountId = :accountId AND saved = 1")
    suspend fun savedIds(accountId: Long): List<Long>

    @Query("UPDATE contacts SET saved = 0 WHERE accountId = :accountId AND id = :id")
    suspend fun unsave(accountId: Long, id: Long)

    @Query("DELETE FROM contacts WHERE accountId = :accountId")
    suspend fun clear(accountId: Long)
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox WHERE accountId = :accountId ORDER BY createdAt ASC, cid DESC")
    suspend fun pending(accountId: Long): List<OutboxEntity>

    @Query(
        "SELECT * FROM outbox AS queued WHERE accountId = :accountId AND cid = " +
            "(SELECT cid FROM outbox WHERE accountId = :accountId AND chatId = queued.chatId " +
            "ORDER BY createdAt DESC, cid ASC LIMIT 1)",
    )
    fun observeLatestByChat(accountId: Long): Flow<List<OutboxEntity>>

    @Query(
        "SELECT * FROM outbox WHERE accountId = :accountId AND chatId = :chatId " +
            "ORDER BY createdAt ASC, cid DESC",
    )
    fun observeChat(accountId: Long, chatId: Long): Flow<List<OutboxEntity>>

    @Query("SELECT * FROM outbox WHERE accountId = :accountId AND cid = :cid")
    suspend fun entry(accountId: Long, cid: Long): OutboxEntity?

    @Query("SELECT * FROM outbox WHERE accountId = :accountId AND cid IN (:cids)")
    suspend fun entries(accountId: Long, cids: List<Long>): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox WHERE accountId = :accountId AND failed = 0")
    fun observeWaiting(accountId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox WHERE accountId = :accountId AND failed = 0 AND attachments IS NOT NULL")
    suspend fun waitingWithFiles(accountId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: OutboxEntity)

    @Query("UPDATE outbox SET attempts = attempts + 1, failed = :failed WHERE accountId = :accountId AND cid = :cid")
    suspend fun recordAttempt(accountId: Long, cid: Long, failed: Boolean)

    @Query("UPDATE outbox SET failed = 0 WHERE accountId = :accountId AND cid = :cid")
    suspend fun requeue(accountId: Long, cid: Long)

    @Query("DELETE FROM outbox WHERE accountId = :accountId AND cid = :cid")
    suspend fun delete(accountId: Long, cid: Long): Int

    @Query("DELETE FROM outbox WHERE accountId = :accountId")
    suspend fun clear(accountId: Long)
}

@Dao
interface AccountDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun account(id: Long): AccountEntity?

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts WHERE accountId = :accountId")
    fun observeAll(accountId: Long): Flow<List<DraftEntity>>

    @Query("SELECT * FROM drafts WHERE accountId = :accountId AND chatId = :chatId")
    suspend fun draft(accountId: Long, chatId: Long): DraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE accountId = :accountId AND chatId = :chatId")
    suspend fun delete(accountId: Long, chatId: Long)

    @Query("DELETE FROM drafts WHERE accountId = :accountId")
    suspend fun clear(accountId: Long)
}

@Dao
interface ChatSettingsDao {
    @Query("SELECT * FROM chat_settings WHERE accountId = :accountId AND chatId = :chatId")
    suspend fun settings(accountId: Long, chatId: Long): ChatSettingsEntity?

    @Query("SELECT * FROM chat_settings WHERE accountId = :accountId")
    suspend fun all(accountId: Long): List<ChatSettingsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: ChatSettingsEntity)

    @Query("DELETE FROM chat_settings WHERE accountId = :accountId")
    suspend fun clear(accountId: Long)
}

@Dao
interface SyncStateDao {
    @Query("SELECT value FROM sync_state WHERE accountId = :accountId AND `key` = :key")
    suspend fun value(accountId: Long, key: String): String?

    @Query("SELECT value FROM sync_state WHERE accountId = :accountId AND `key` = :key")
    fun observeValue(accountId: Long, key: String): Flow<String?>

    @Query("DELETE FROM sync_state WHERE accountId = :accountId AND `key` = :key")
    suspend fun remove(accountId: Long, key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(state: SyncStateEntity)

    @Query("DELETE FROM sync_state WHERE accountId = :accountId")
    suspend fun clear(accountId: Long)
}

@Dao
interface E2eeDao {
    @Query("SELECT * FROM e2ee_sessions WHERE accountId = :accountId")
    suspend fun sessions(accountId: Long): List<E2eeSessionEntity>

    @Query("SELECT * FROM e2ee_sessions WHERE accountId = :accountId AND chatId = :chatId")
    suspend fun session(accountId: Long, chatId: Long): E2eeSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSession(session: E2eeSessionEntity)

    @Query("DELETE FROM e2ee_sessions WHERE accountId = :accountId AND chatId = :chatId")
    suspend fun deleteSession(accountId: Long, chatId: Long)

    @Query("SELECT * FROM e2ee_texts WHERE accountId = :accountId AND chatId = :chatId AND wire = :wire")
    suspend fun text(accountId: Long, chatId: Long, wire: String): E2eeTextEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putText(text: E2eeTextEntity)

    @Query("DELETE FROM e2ee_sessions WHERE accountId = :accountId")
    suspend fun clearSessions(accountId: Long)

    @Query("DELETE FROM e2ee_texts WHERE accountId = :accountId")
    suspend fun clearTexts(accountId: Long)
}

/**
 * [MessageDao.markDeleted] in slices: the ids come from a server push, and SQLite refuses a
 * statement with more variables than it allows — a push naming tens of thousands of messages
 * threw inside the push collector.
 */
suspend fun MessageDao.markDeletedAll(accountId: Long, ids: Collection<String>) {
    ids.chunked(SQL_VARIABLES_PER_STATEMENT).forEach { markDeleted(accountId, it) }
}

private const val SQL_VARIABLES_PER_STATEMENT = 500

@Dao
interface WebAppValueDao {
    @Query("SELECT value FROM webapp_values WHERE accountId = :accountId AND botId = :botId AND backend = :backend AND `key` = :key")
    suspend fun value(accountId: Long, botId: Long, backend: Int, key: String): String?

    @Query("SELECT COUNT(*) FROM webapp_values WHERE accountId = :accountId AND botId = :botId AND backend = :backend")
    suspend fun count(accountId: Long, botId: Long, backend: Int): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(value: WebAppValueEntity)

    @Query("DELETE FROM webapp_values WHERE accountId = :accountId AND botId = :botId AND backend = :backend AND `key` = :key")
    suspend fun remove(accountId: Long, botId: Long, backend: Int, key: String)

    @Query("DELETE FROM webapp_values WHERE accountId = :accountId AND botId = :botId AND backend = :backend")
    suspend fun clear(accountId: Long, botId: Long, backend: Int)

    @Query("DELETE FROM webapp_values WHERE accountId = :accountId")
    suspend fun clear(accountId: Long)
}
