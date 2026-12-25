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

private const val V4_OUTBOX = """
    CREATE TABLE IF NOT EXISTS `outbox` (
        `accountId` INTEGER NOT NULL, `cid` INTEGER NOT NULL, `chatId` INTEGER NOT NULL,
        `text` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `attempts` INTEGER NOT NULL,
        `failed` INTEGER NOT NULL, `replyToId` INTEGER,
        PRIMARY KEY(`accountId`, `cid`))
"""

/** Runs the real migration SQL against a hand-built version 4 `outbox` table. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class OutboxElementsMigrationTest {
    private lateinit var file: File
    private lateinit var helper: SupportSQLiteOpenHelper

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        file = File(context.cacheDir, "outbox-elements-migration-test.db").apply { delete() }
        helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(V4_OUTBOX)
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
    fun aQueuedMessageSurvivesTheMigrationWithoutFormatting() {
        val db = helper.writableDatabase
        db.execSQL("INSERT INTO outbox VALUES (1, -5, 7, 'hi', 100, 0, 0, 42)")

        KometDatabase.MIGRATION_4_5.migrate(db)

        db.query("SELECT text, replyToId, elements FROM outbox").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("hi", cursor.getString(0))
            assertEquals(42L, cursor.getLong(1))
            assertNull(cursor.getString(2))
        }
    }

    @Test
    fun theMigratedTableStoresFormatting() {
        val db = helper.writableDatabase
        KometDatabase.MIGRATION_4_5.migrate(db)

        db.execSQL(
            "INSERT INTO outbox VALUES " +
                """(1, -6, 7, 'bold', 100, 0, 0, NULL, '[{"type":"STRONG","from":0,"length":4}]')""",
        )

        db.query("SELECT elements FROM outbox WHERE cid = -6").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("""[{"type":"STRONG","from":0,"length":4}]""", cursor.getString(0))
        }
    }
}
