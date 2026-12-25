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

private const val V3_CHAT_SETTINGS = """
    CREATE TABLE IF NOT EXISTS `chat_settings` (
        `accountId` INTEGER NOT NULL, `chatId` INTEGER NOT NULL, `wallpaper` TEXT,
        `encryptionState` TEXT, `confirmBeforeSend` INTEGER NOT NULL,
        PRIMARY KEY(`accountId`, `chatId`))
"""

/** Runs the real migration SQL against a hand-built version 3 `chat_settings` table. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class ChatSettingsMigrationTest {
    private lateinit var file: File
    private lateinit var helper: SupportSQLiteOpenHelper

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        file = File(context.cacheDir, "chat-settings-migration-test.db").apply { delete() }
        helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(file.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(V3_CHAT_SETTINGS)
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
    fun existingSettingsKeepTheirValuesAndGetNoKey() {
        val db = helper.writableDatabase
        db.execSQL("INSERT INTO chat_settings VALUES (1, 5, 'sunset.png', NULL, 1)")

        KometDatabase.MIGRATION_3_4.migrate(db)

        db.query("SELECT wallpaper, confirmBeforeSend, encryptionKey FROM chat_settings")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("sunset.png", cursor.getString(0))
                assertEquals(1, cursor.getInt(1))
                assertNull(cursor.getString(2))
            }
    }

    @Test
    fun theMigratedTableStoresAKey() {
        val db = helper.writableDatabase
        KometDatabase.MIGRATION_3_4.migrate(db)

        db.execSQL(
            "INSERT INTO chat_settings VALUES (1, 5, NULL, 'ENABLED', 0, 'wrapped-secret')",
        )

        db.query("SELECT encryptionState, encryptionKey FROM chat_settings").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("ENABLED", cursor.getString(0))
            assertEquals("wrapped-secret", cursor.getString(1))
        }
    }
}
