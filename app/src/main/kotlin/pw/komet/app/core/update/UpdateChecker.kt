package pw.komet.app.core.update

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pw.komet.app.BuildConfig
import java.net.HttpURLConnection
import java.net.URL

enum class UpdateCheckStatus { Available, UpToDate, Failed }

class UpdateCheckResult(val status: UpdateCheckStatus, val update: AppUpdate? = null)

/**
 * The original's `UpdateChecker`: `latest.json` under the address the build was given
 * ([BuildConfig.UPDATE_URL], none turning updates off), fetched with a minute's cache-buster and
 * `no-cache`, and offered only when newer than this build. By itself it looks at most every six
 * hours and stays quiet about a version the user skipped; the settings row asks at once.
 */
object UpdateChecker {
    private const val PREFS = "komet_update"
    private const val LAST_CHECK = "update_last_check_ms"
    private const val SKIPPED_TAG = "update_skipped_tag"
    private const val INTERVAL_MILLIS = 6L * 60 * 60 * 1000
    private const val TIMEOUT_MILLIS = 15_000

    val configured: Boolean get() = BuildConfig.UPDATE_URL.isNotEmpty()

    /** The automatic check: the interval and a skipped version both apply. */
    suspend fun check(context: Context): AppUpdate? {
        if (!configured) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(LAST_CHECK, 0L)
        if (last != 0L && now - last in 0 until INTERVAL_MILLIS) return null
        val update = try {
            fetchNewer(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        prefs.edit { putLong(LAST_CHECK, now) }
        return update?.takeIf { prefs.getString(SKIPPED_TAG, null) != it.tag }
    }

    /** The settings row: no interval, no skipping. */
    suspend fun checkNow(context: Context): UpdateCheckResult {
        if (!configured) return UpdateCheckResult(UpdateCheckStatus.Failed)
        return try {
            val update = fetchNewer(context)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putLong(LAST_CHECK, System.currentTimeMillis()) }
            if (update == null) UpdateCheckResult(UpdateCheckStatus.UpToDate) else UpdateCheckResult(UpdateCheckStatus.Available, update)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            UpdateCheckResult(UpdateCheckStatus.Failed)
        }
    }

    fun skip(context: Context, tag: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(SKIPPED_TAG, tag) }
    }

    private suspend fun fetchNewer(context: Context): AppUpdate? {
        val update = AppUpdate.parse(fetchManifest())
            ?.let { it.copy(assets = it.assets.filter { asset -> asset.trustworthy(BuildConfig.UPDATE_URL) }) }
            ?: throw IllegalStateException("malformed manifest")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        val build = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt() else info.versionCode
        return update.takeIf { AppUpdate.isNewer(info.versionName.orEmpty(), build, it) }
    }

    private suspend fun fetchManifest(): String = withContext(Dispatchers.IO) {
        val minute = System.currentTimeMillis() / 60_000
        val connection = URL("${BuildConfig.UPDATE_URL}/latest.json?t=$minute").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.setRequestProperty("User-Agent", "KometUpdateChecker")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-cache")
            connection.useCaches = false
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IllegalStateException("HTTP ${connection.responseCode}")
            connection.inputStream.use { input ->
                val bytes = input.readNBytesCompat(MAX_MANIFEST_BYTES + 1)
                if (bytes.size > MAX_MANIFEST_BYTES) throw IllegalStateException("manifest too large")
                bytes.toString(Charsets.UTF_8)
            }
        } finally {
            connection.disconnect()
        }
    }
}

private const val MAX_MANIFEST_BYTES = 256 * 1024

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
