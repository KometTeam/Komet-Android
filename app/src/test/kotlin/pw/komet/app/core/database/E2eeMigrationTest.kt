package pw.komet.app.core.database

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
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

/** Runs the real 7 → 8 SQL: the end-to-end tables appear beside what was there, keyed per account and chat. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class E2eeMigrationTest {
    private lateinit var file: File
    private lateinit var helper: SupportSQLiteOpenHelper

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        file = File(context.cacheDir, "e2ee-migration-test.db").apply { delete() }
        helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_state` (`accountId` INTEGER NOT NULL, `key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`accountId`, `key`))")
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
    fun theTablesAppearAndASessionIsOnePerAccountAndChat() {
        val db = helper.writableDatabase
        db.execSQL("INSERT INTO sync_state VALUES (1, 'chat_marker', '0')")

        KometDatabase.MIGRATION_7_8.migrate(db)

        db.execSQL("INSERT INTO e2ee_sessions VALUES (1, 3, 2, 'offered', NULL, NULL, 0, NULL, '5', 10)")
        db.execSQL("INSERT OR REPLACE INTO e2ee_sessions VALUES (1, 3, 2, 'established', x'01', x'02', 1, NULL, NULL, 11)")
        db.execSQL("INSERT INTO e2ee_texts VALUES (1, 3, 'ab', 1, x'03')")
        db.query("SELECT phase, verified FROM e2ee_sessions").use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals("established", cursor.getString(0))
        }
        db.query("SELECT value FROM sync_state").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("0", cursor.getString(0))
        }
    }
}
