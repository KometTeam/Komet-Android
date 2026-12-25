package pw.komet.app.core.database

import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

private const val V1_CHATS = """
    CREATE TABLE IF NOT EXISTS `chats` (
        `accountId` INTEGER NOT NULL, `id` INTEGER NOT NULL, `type` TEXT NOT NULL,
        `title` TEXT, `iconUrl` TEXT, `lastEventTime` INTEGER NOT NULL,
        `lastMessageTime` INTEGER NOT NULL, `unreadCount` INTEGER NOT NULL,
        `favIndex` INTEGER NOT NULL, `dontDisturbUntil` INTEGER NOT NULL, `status` TEXT,
        `archived` INTEGER NOT NULL, `payload` TEXT NOT NULL, `cachedAt` INTEGER NOT NULL,
        PRIMARY KEY(`accountId`, `id`))
"""

/** Exercises the real migration SQL against a hand-built version 1 `chats` table. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ChatMigrationTest {
    private lateinit var file: File
    private lateinit var helper: SupportSQLiteOpenHelper

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        file = File(context.cacheDir, "migration-test.db").apply { delete() }
        helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(V1_CHATS)
                        db.execSQL(
                            "CREATE INDEX IF NOT EXISTS index_chats_accountId_archived " +
                                "ON chats (accountId, archived)",
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, old: Int, new: Int) = Unit
                })
                .build(),
        )
    }

    @After
    fun tearDown() {
        helper.close()
        file.delete()
    }

    private fun insertV1Chat(db: SupportSQLiteDatabase, id: Long, archived: Int) {
        db.execSQL(
            "INSERT INTO chats VALUES (1, ?, 'DIALOG', 'c', NULL, 0, 0, 0, 0, 0, NULL, ?, '{}', 0)",
            arrayOf<Any>(id, archived),
        )
    }

    @Test
    fun serverHiddenChatsMoveOutOfTheArchiveColumn() {
        val db = helper.writableDatabase
        insertV1Chat(db, id = 1, archived = 1)
        insertV1Chat(db, id = 2, archived = 0)

        KometDatabase.MIGRATION_1_2.migrate(db)

        db.query("SELECT id, hidden, archived FROM chats ORDER BY id").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1L, cursor.getLong(0))
            assertEquals(1, cursor.getInt(1))
            assertEquals(0, cursor.getInt(2))

            assertTrue(cursor.moveToNext())
            assertEquals(2L, cursor.getLong(0))
            assertEquals(0, cursor.getInt(1))
            assertEquals(0, cursor.getInt(2))
        }
    }

    @Test
    fun theMigrationSwapsTheIndexToMatchTheNewSchema() {
        val db = helper.writableDatabase
        insertV1Chat(db, id = 1, archived = 0)

        KometDatabase.MIGRATION_1_2.migrate(db)

        val indices = mutableListOf<String>()
        db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'chats'")
            .use { cursor ->
                while (cursor.moveToNext()) indices.add(cursor.getString(0))
            }
        assertTrue("index_chats_accountId_hidden_archived" in indices)
        assertTrue("index_chats_accountId_archived" !in indices)
    }

    @Test
    fun theMigratedTableStillAcceptsTheV1Columns() {
        val db = helper.writableDatabase
        KometDatabase.MIGRATION_1_2.migrate(db)

        db.execSQL(
            "INSERT INTO chats (accountId, id, type, lastEventTime, lastMessageTime, " +
                "unreadCount, favIndex, dontDisturbUntil, hidden, archived, payload, cachedAt) " +
                "VALUES (1, 9, 'DIALOG', 0, 0, 0, 0, 0, 0, 1, '{}', 0)",
        )

        db.query("SELECT archived FROM chats WHERE id = 9").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
    }
}
