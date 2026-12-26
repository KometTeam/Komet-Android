package pw.komet.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AccountEntity::class,
        ContactEntity::class,
        ChatEntity::class,
        ChatParticipantEntity::class,
        MessageEntity::class,
        OutboxEntity::class,
        DraftEntity::class,
        ChatSettingsEntity::class,
        SyncStateEntity::class,
        WebAppValueEntity::class,
        E2eeSessionEntity::class,
        E2eeTextEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
abstract class KometDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao

    abstract fun contacts(): ContactDao

    abstract fun chats(): ChatDao

    abstract fun messages(): MessageDao

    abstract fun outbox(): OutboxDao

    abstract fun drafts(): DraftDao

    abstract fun chatSettings(): ChatSettingsDao

    abstract fun syncState(): SyncStateDao

    abstract fun webAppValues(): WebAppValueDao

    abstract fun e2ee(): E2eeDao

    /** Drops everything an account owns; the account row itself goes last. */
    suspend fun eraseAccount(accountId: Long) = withTransaction {
        outbox().clear(accountId)
        drafts().clear(accountId)
        chatSettings().clear(accountId)
        messages().clear(accountId)
        chats().clearParticipants(accountId)
        chats().clear(accountId)
        contacts().clear(accountId)
        syncState().clear(accountId)
        webAppValues().clear(accountId)
        e2ee().clearSessions(accountId)
        e2ee().clearTexts(accountId)
        accounts().delete(accountId)
    }

    companion object {
        private const val NAME = "komet.db"

        /** `archived` used to double as "hidden by the server"; the two are now separate. */
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chats ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE chats SET hidden = archived, archived = 0")
                db.execSQL("DROP INDEX IF EXISTS index_chats_accountId_archived")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_chats_accountId_hidden_archived " +
                        "ON chats (accountId, hidden, archived)",
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE outbox ADD COLUMN replyToId INTEGER")
            }
        }

        /** Per-chat encryption keys, wrapped by [pw.komet.app.backend.TokenCrypto]. */
        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_settings ADD COLUMN encryptionKey TEXT")
            }
        }

        /** Formatting the composer put on a queued message, as the wire `elements` JSON. */
        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE outbox ADD COLUMN elements TEXT")
            }
        }

        /** Files the composer attached to a queued message, as [PendingAttachment] JSON. */
        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE outbox ADD COLUMN attachments TEXT")
            }
        }

        /** Mini apps' device and secure storage, and their biometry consent. */
        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `webapp_values` (`accountId` INTEGER NOT NULL, `botId` INTEGER NOT NULL, " +
                        "`backend` INTEGER NOT NULL, `key` TEXT NOT NULL, `value` TEXT NOT NULL, " +
                        "PRIMARY KEY(`accountId`, `botId`, `backend`, `key`))",
                )
            }
        }

        /** End-to-end sessions of dialogs and the plaintexts their spent message keys gave. */
        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `e2ee_sessions` (`accountId` INTEGER NOT NULL, `chatId` INTEGER NOT NULL, " +
                        "`peerId` INTEGER NOT NULL, `phase` TEXT NOT NULL, `state` BLOB, `peerPublic` BLOB, " +
                        "`verified` INTEGER NOT NULL, `offerText` TEXT, `offerMessageId` TEXT, `updated` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`accountId`, `chatId`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `e2ee_texts` (`accountId` INTEGER NOT NULL, `chatId` INTEGER NOT NULL, " +
                        "`wire` TEXT NOT NULL, `kind` INTEGER NOT NULL, `sealed` BLOB, " +
                        "PRIMARY KEY(`accountId`, `chatId`, `wire`))",
                )
            }
        }

        @Volatile
        private var instance: KometDatabase? = null

        fun get(context: Context): KometDatabase = instance ?: synchronized(this) {
            instance ?: build(context.applicationContext).also { instance = it }
        }

        private fun build(context: Context): KometDatabase =
            Room.databaseBuilder(context, KometDatabase::class.java, NAME)
                .openHelperFactory(DatabaseEncryption.factory(context, NAME))
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                )
                .build()
    }
}
