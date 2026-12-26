package pw.komet.app.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Every row that belongs to an account carries `accountId` in its primary key, so two
 * accounts can hold the same chat or contact id without colliding.
 */
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: Long,
    val phone: String?,
    val name: String?,
    val avatarUrl: String?,
    val updatedAt: Long,
)

@Entity(
    tableName = "contacts",
    primaryKeys = ["accountId", "id"],
    indices = [Index("accountId", "saved"), Index("accountId", "name")],
)
data class ContactEntity(
    val accountId: Long,
    val id: Long,
    val name: String,
    val phone: String,
    val avatarUrl: String?,
    val verified: Boolean,
    val saved: Boolean,
    val seenRecently: Boolean,
    val updateTime: Long,
    val payload: String?,
)

/**
 * [payload] keeps the raw server row so the parser stays the only place that reads the
 * protocol; the extracted columns exist for ordering and filtering.
 */
@Entity(
    tableName = "chats",
    primaryKeys = ["accountId", "id"],
    indices = [Index("accountId", "lastEventTime"), Index("accountId", "hidden", "archived")],
)
data class ChatEntity(
    val accountId: Long,
    val id: Long,
    val type: String,
    val title: String?,
    val iconUrl: String?,
    val lastEventTime: Long,
    val lastMessageTime: Long,
    val unreadCount: Int,
    val favIndex: Int,
    val dontDisturbUntil: Long,
    val status: String?,
    /** The server dropped it from the list (`in_list == 2`); not the same as archived. */
    val hidden: Boolean,
    val archived: Boolean,
    val payload: String,
    val cachedAt: Long,
)

@Entity(
    tableName = "chat_participants",
    primaryKeys = ["accountId", "chatId", "participantId"],
    indices = [Index("accountId", "participantId")],
)
data class ChatParticipantEntity(
    val accountId: Long,
    val chatId: Long,
    val participantId: Long,
    val readMark: Long,
    val admin: Boolean,
    val owner: Boolean,
)

@Entity(
    tableName = "messages",
    primaryKeys = ["accountId", "id"],
    indices = [Index("accountId", "chatId", "time"), Index("accountId", "chatId", "deleted")],
)
data class MessageEntity(
    val accountId: Long,
    val id: String,
    val chatId: Long,
    val senderId: Long,
    val time: Long,
    val text: String?,
    val status: String?,
    val deleted: Boolean,
    val payload: String,
)

/** A message the user sent that the server has not acknowledged yet. */
@Entity(
    tableName = "outbox",
    primaryKeys = ["accountId", "cid"],
    indices = [Index("accountId", "chatId")],
)
data class OutboxEntity(
    val accountId: Long,
    val cid: Long,
    val chatId: Long,
    val text: String,
    val createdAt: Long,
    val attempts: Int,
    val failed: Boolean,
    val replyToId: Long?,
    val elements: String?,
    val attachments: String?,
)

@Entity(tableName = "drafts", primaryKeys = ["accountId", "chatId"])
data class DraftEntity(
    val accountId: Long,
    val chatId: Long,
    val text: String,
    val updatedAt: Long,
)

@Entity(tableName = "chat_settings", primaryKeys = ["accountId", "chatId"])
data class ChatSettingsEntity(
    val accountId: Long,
    val chatId: Long,
    val wallpaper: String?,
    val encryptionState: String?,
    val encryptionKey: String?,
    val confirmBeforeSend: Boolean,
)

/** Per-account cursors and markers: chat marker, contacts sync, presence sync. */
@Entity(tableName = "sync_state", primaryKeys = ["accountId", "key"])
data class SyncStateEntity(
    val accountId: Long,
    val key: String,
    val value: String,
)

/**
 * What a bot's mini app keeps on the device (the original's `WebAppStorage`): [backend] 0 is its
 * device storage, 1 its secure storage — values wrapped by the Keystore — and 2 the biometry
 * consent and token. Every row belongs to one account and one bot.
 */
@Entity(tableName = "webapp_values", primaryKeys = ["accountId", "botId", "backend", "key"])
data class WebAppValueEntity(
    val accountId: Long,
    val botId: Long,
    val backend: Int,
    val key: String,
    val value: String,
)

/**
 * An end-to-end session of one dialog: its phase, the ratchet [state] sealed by the account's local
 * key, the peer's identity key and whether it was checked in person.
 */
@Entity(tableName = "e2ee_sessions", primaryKeys = ["accountId", "chatId"])
class E2eeSessionEntity(
    val accountId: Long,
    val chatId: Long,
    val peerId: Long,
    val phase: String,
    val state: ByteArray?,
    val peerPublic: ByteArray?,
    val verified: Boolean,
    val offerText: String?,
    val offerMessageId: String?,
    val updated: Long,
)

/**
 * What one end-to-end ciphertext turned out to be, keyed by the ciphertext's hash: a message key
 * is spent once, so the plaintext is kept, sealed by the account's local key.
 */
@Entity(tableName = "e2ee_texts", primaryKeys = ["accountId", "chatId", "wire"])
class E2eeTextEntity(
    val accountId: Long,
    val chatId: Long,
    val wire: String,
    val kind: Int,
    val sealed: ByteArray?,
)
