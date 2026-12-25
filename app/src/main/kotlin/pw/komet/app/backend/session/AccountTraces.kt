package pw.komet.app.backend.session

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebViewDatabase
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.core.calls.CallManager
import pw.komet.app.core.database.KometDatabase
import pw.komet.app.core.security.AppLock
import pw.komet.app.core.work.OutboxWorker
import java.io.File

/**
 * What a signed-out account leaves beside its rows and media caches, wiped with them: a call still
 * going, the queued sends' worker, pictures in memory, the default WebView's cookies and storage,
 * the recently used animoji, scratch files of sends and exports, the passcode and archive code that
 * guarded the account (Telegram drops its passcode with the last account), and the database's free
 * pages, rewritten away so the erased rows cannot be read back from the file.
 */
internal object AccountTraces {
    /** At the moment of signing out, before anything slower runs. */
    fun leaveNow(context: Context) {
        runCatching { if (CallManager.state.value?.live == true) CallManager.hangUp() }
        runCatching { OutboxWorker.cancel(context) }
    }

    suspend fun erase(context: Context, database: KometDatabase) {
        withContext(Dispatchers.Main) {
            runCatching { context.imageLoader.memoryCache?.clear() }
            runCatching {
                CookieManager.getInstance().apply {
                    removeAllCookies(null)
                    flush()
                }
                WebStorage.getInstance().deleteAllData()
                WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
                @Suppress("DEPRECATION")
                WebViewDatabase.getInstance(context).clearFormData()
            }
            runCatching { AppLock.disable() }
            runCatching { AppLock.archive.disable() }
        }
        withContext(Dispatchers.IO) {
            context.getSharedPreferences("animoji", Context.MODE_PRIVATE).edit().clear().commit()
            SCRATCH.forEach { name -> File(context.cacheDir, name).listFiles()?.forEach { it.deleteRecursively() } }
            File(context.cacheDir, "WebView/Default/HTTP Cache").deleteRecursively()
            runCatching {
                val db = database.openHelper.writableDatabase
                db.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
                db.execSQL("VACUUM")
                db.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
            }
        }
    }

    private val SCRATCH = listOf("outbox-media", "uploads", "export", "open", "webapp_downloads")
}
