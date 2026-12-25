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

/** Runs the real 6 → 7 SQL: the mini apps' table appears beside what was there, keyed per bot. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class WebAppValuesMigrationTest {
    private lateinit var file: File
    private lateinit var helper: SupportSQLiteOpenHelper

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        file = File(context.cacheDir, "webapp-values-migration-test.db").apply { delete() }
        helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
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
    fun theTableAppearsAndAKeyIsOnePerAccountBotAndStorage() {
        val db = helper.writableDatabase
        db.execSQL("INSERT INTO sync_state VALUES (1, 'chat_marker', '0')")

        KometDatabase.MIGRATION_6_7.migrate(db)

        db.execSQL("INSERT INTO webapp_values VALUES (1, 77, 0, 'theme', 'dark')")
        db.execSQL("INSERT INTO webapp_values VALUES (1, 77, 1, 'theme', 'wrapped')")
        db.execSQL("INSERT OR REPLACE INTO webapp_values VALUES (1, 77, 0, 'theme', 'light')")
        db.query("SELECT backend, value FROM webapp_values ORDER BY backend").use { cursor ->
            assertEquals(2, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals("light", cursor.getString(1))
        }
        db.query("SELECT value FROM sync_state").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("0", cursor.getString(0))
        }
    }
}
