package pw.komet.app.core.update

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.BuildConfig

enum class UpdateCheckStatus { Available, UpToDate, Failed }

class UpdateCheckResult(val status: UpdateCheckStatus, val update: AppUpdate? = null)

object UpdateChecker {
    private const val PREFS = "komet_update"
    private const val BETA = "update_beta"
    private const val LAST_CHECK = "update_last_check_ms"
    private const val SKIPPED_TAG = "update_skipped_tag"
    private const val INTERVAL_MILLIS = 6L * 60 * 60 * 1000
    private const val TIMEOUT_MILLIS = 15_000

    val stableAvailable: Boolean get() = BuildConfig.UPDATE_URL.isNotEmpty()

    fun channel(context: Context): UpdateChannel {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.getBoolean(BETA, false)) UpdateChannel.Beta else UpdateChannel.Stable
    }

    fun select(context: Context, channel: UpdateChannel) {
        if (channel(context) == channel) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putBoolean(BETA, channel == UpdateChannel.Beta)
            remove(LAST_CHECK)
        }
    }

    /** The automatic check: the interval and a skipped version both apply. */
    suspend fun check(context: Context): AppUpdate? {
        val channel = channel(context)
        if (channel == UpdateChannel.Stable && !stableAvailable) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(LAST_CHECK, 0L)
        if (last != 0L && now - last in 0 until INTERVAL_MILLIS) return null
        val update = try {
            fetchNewer(context, channel)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        if (channel(context) != channel) return null
        prefs.edit { putLong(LAST_CHECK, now) }
        return update?.takeIf { prefs.getString(SKIPPED_TAG, null) != it.tag }
    }

    /** The settings row: no interval, no skipping. */
    suspend fun checkNow(context: Context): UpdateCheckResult {
        val channel = channel(context)
        if (channel == UpdateChannel.Stable && !stableAvailable) return UpdateCheckResult(UpdateCheckStatus.Failed)
        return try {
            val update = fetchNewer(context, channel)
            if (channel(context) != channel) return UpdateCheckResult(UpdateCheckStatus.Failed)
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

    internal suspend fun publicationDates(onPublished: (UpdateChannel, Long) -> Unit) = coroutineScope {
        if (stableAvailable) launch {
            optionalRead { stableManifest()?.published }?.let { onPublished(UpdateChannel.Stable, it) }
        }
        val github = optionalRead { githubReleases() }
        github?.published?.let { onPublished(UpdateChannel.Beta, it) }
        if (!stableAvailable) github?.stablePublished?.let { onPublished(UpdateChannel.Stable, it) }
    }

    private suspend fun <T> optionalRead(read: suspend () -> T?): T? = try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun githubReleases(): GitHubUpdates.Latest? = withContext(Dispatchers.IO) {
        GitHubUpdates.parse(fetchJson(UpdateChannel.Beta, GitHubUpdates.RELEASES, "application/vnd.github+json"))
    }

    private suspend fun stableManifest(): AppUpdate? = withContext(Dispatchers.IO) {
        if (!stableAvailable) return@withContext null
        val minute = System.currentTimeMillis() / 60_000
        AppUpdate.parse(fetchJson(UpdateChannel.Stable, "${BuildConfig.UPDATE_URL}/latest.json?t=$minute"))
    }

    private suspend fun fetchNewer(context: Context, channel: UpdateChannel): AppUpdate? = withContext(Dispatchers.IO) {
        val update = when (channel) {
            UpdateChannel.Stable -> stableManifest()
            UpdateChannel.Beta -> {
                val url = githubReleases()?.manifest ?: error("No published update manifest")
                AppUpdate.parse(fetchJson(channel, url))
            }
        } ?: error("Malformed manifest")
        val assets = update.assets.filter { it.trustworthy(BuildConfig.UPDATE_URL, channel) }
        check(assets.isNotEmpty()) { "No trustworthy assets" }
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        val build = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt() else info.versionCode
        update.copy(assets = assets, channel = channel).takeIf { AppUpdate.isNewer(info.versionName.orEmpty(), build, it) }
    }

    private fun fetchJson(channel: UpdateChannel, url: String, accept: String = "application/json"): String =
        withUpdateResponse(channel, url, TIMEOUT_MILLIS, "KometUpdateChecker", accept) { connection ->
            connection.inputStream.use { input ->
                val bytes = input.readNBytesCompat(MAX_MANIFEST_BYTES + 1)
                if (bytes.size > MAX_MANIFEST_BYTES) throw IllegalStateException("manifest too large")
                bytes.toString(Charsets.UTF_8)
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
