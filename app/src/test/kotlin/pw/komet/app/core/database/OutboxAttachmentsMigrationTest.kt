package pw.komet.app.core.database

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

private const val V5_OUTBOX = """
    CREATE TABLE IF NOT EXISTS `outbox` (
        `accountId` INTEGER NOT NULL, `cid` INTEGER NOT NULL, `chatId` INTEGER NOT NULL,
        `text` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `attempts` INTEGER NOT NULL,
        `failed` INTEGER NOT NULL, `replyToId` INTEGER, `elements` TEXT,
        PRIMARY KEY(`accountId`, `cid`))
"""

/** Runs the real migration SQL against a hand-built version 5 `outbox` table. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class OutboxAttachmentsMigrationTest {
    private lateinit var file: File
    private lateinit var helper: SupportSQLiteOpenHelper

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        file = File(context.cacheDir, "outbox-attachments-migration-test.db").apply { delete() }
        helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(V5_OUTBOX)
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

    @Test
    fun aQueuedMessageSurvivesTheMigrationWithoutAttachments() {
        val db = helper.writableDatabase
        db.execSQL(
            "INSERT INTO outbox VALUES " +
                """(1, -5, 7, 'hi', 100, 0, 0, 42, '[{"type":"STRONG","from":0,"length":2}]')""",
        )

        KometDatabase.MIGRATION_5_6.migrate(db)

        db.query("SELECT text, replyToId, elements, attachments FROM outbox").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("hi", cursor.getString(0))
            assertEquals(42L, cursor.getLong(1))
            assertEquals("""[{"type":"STRONG","from":0,"length":2}]""", cursor.getString(2))
            assertNull(cursor.getString(3))
        }
    }

    @Test
    fun theMigratedTableStoresPickedFiles() {
        val db = helper.writableDatabase
        KometDatabase.MIGRATION_5_6.migrate(db)

        val staged = """[{"kind":"PHOTO","uri":"file:///tmp/a.jpg","name":"a.jpg"}]"""
        db.execSQL("INSERT INTO outbox VALUES (1, -6, 7, '', 100, 0, 0, NULL, NULL, '$staged')")

        db.query("SELECT attachments FROM outbox WHERE cid = -6").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(staged, cursor.getString(0))
        }
    }
}
