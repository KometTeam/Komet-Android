package pw.komet.app.core.update

import pw.komet.app.BuildConfig
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import pw.komet.app.core.net.declaredLength

enum class UpdateInstallStatus { Started, NoAsset, DownloadFailed, Corrupted, NeedsPermission, InstallFailed }

/**
 * The original's `UpdateInstaller`: the APK for this device's ABI (else the universal one) is
 * downloaded into `<cache>/updates` under `.part`, its length and SHA-256 checked as it comes —
 * a file that does not match is never handed on — and given to the system installer through
 * the `FileProvider`. Android asks once whether Komet may install apps; until it may, the
 * system page for that is opened instead (the original leaves it to `open_filex`).
 */
object UpdateInstaller {
    private const val DIRECTORY = "updates"
    private const val TIMEOUT_MILLIS = 20_000

    suspend fun downloadAndInstall(context: Context, update: AppUpdate, onProgress: (Float) -> Unit): UpdateInstallStatus {
        val app = context.applicationContext
        val asset = update.apkFor(Build.SUPPORTED_ABIS.toList())?.takeIf { it.trustworthy(BuildConfig.UPDATE_URL) }
            ?: return UpdateInstallStatus.NoAsset
        val file = try {
            download(app, asset, update.fileKey, onProgress)
        } catch (_: ChecksumMismatch) {
            return UpdateInstallStatus.Corrupted
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            return UpdateInstallStatus.DownloadFailed
        }
        return install(app, file)
    }

    fun install(context: Context, file: File): UpdateInstallStatus {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settings) }
            return UpdateInstallStatus.NeedsPermission
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(view)
            UpdateInstallStatus.Started
        } catch (_: ActivityNotFoundException) {
            UpdateInstallStatus.InstallFailed
        }
    }

    /**
     * The APK already downloaded for [update], if it is here and still the one the manifest names:
     * going back to the installer after granting the permission. A tag published again carries a
     * new build, so the file is keyed by both and its size and hash are checked again — a file of
     * the earlier build was installed over and over, the offer coming back each time.
     */
    suspend fun downloaded(context: Context, update: AppUpdate): File? = withContext(Dispatchers.IO) {
        val asset = update.apkFor(Build.SUPPORTED_ABIS.toList())?.takeIf { it.trustworthy(BuildConfig.UPDATE_URL) }
            ?: return@withContext null
        val file = target(context.applicationContext, update.fileKey).takeIf { it.isFile && it.length() > 0 }
            ?: return@withContext null
        val sizeOk = file.length() == asset.size
        val hashOk = sha256(file) == asset.sha256
        if (sizeOk && hashOk) file else null.also { file.delete() }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private val AppUpdate.fileKey: String get() = "$tag-$build"

    private suspend fun download(context: Context, asset: UpdateAsset, tag: String, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val file = target(context, tag)
            file.parentFile?.listFiles()?.forEach { if (it != file) it.delete() }
            val part = File(file.path + ".part")
            val connection = URL(asset.url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                connection.setRequestProperty("User-Agent", "KometUpdateInstaller")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IllegalStateException("HTTP ${connection.responseCode}")
                val total = connection.declaredLength.takeIf { it > 0 } ?: asset.size
                val digest = MessageDigest.getInstance("SHA-256")
                var received = 0L
                connection.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            received += read
                            if (received > asset.size) throw ChecksumMismatch()
                            if (total > 0) {
                                val fraction = (received.toFloat() / total).coerceIn(0f, 1f)
                                withContext(Dispatchers.Main) { onProgress(fraction) }
                            }
                        }
                    }
                }
                if (received != asset.size) throw ChecksumMismatch()
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (actual != asset.sha256) throw ChecksumMismatch()
                file.delete()
                if (!part.renameTo(file)) throw IllegalStateException("rename")
                file
            } finally {
                connection.disconnect()
                if (part.exists()) part.delete()
            }
        }

    private fun target(context: Context, tag: String): File {
        val safe = tag.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(File(context.cacheDir, DIRECTORY).apply { mkdirs() }, "komet-update-$safe.apk")
    }

    private class ChecksumMismatch : Exception()
}
