package pw.komet.app.core.update

import java.util.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

enum class UpdateChannel { Stable, Beta }

internal fun releaseAgeDays(published: Long?, now: Long, zone: TimeZone): Int? {
    if (published == null || published <= 0L || published > now) return null
    fun localDay(millis: Long) = (millis + zone.getOffset(millis)) / 86_400_000L
    return (localDay(now) - localDay(published)).toInt()
}

/** One release file: its name, where it lies, how long it is and its SHA-256, as `latest.json` lists it. */
data class UpdateAsset(val name: String, val url: String, val size: Long, val sha256: String) {
    fun trustworthy(updateUrl: String, channel: UpdateChannel = UpdateChannel.Stable): Boolean {
        if (size <= 0 || !SHA256.matches(sha256)) return false
        if (channel == UpdateChannel.Beta) return GitHubUpdates.isReleaseAsset(url)
        val address = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        val home = runCatching { java.net.URI(updateUrl) }.getOrNull() ?: return false
        return address.scheme == "https" && address.host != null && address.host.equals(home.host, ignoreCase = true)
    }

    private companion object {
        val SHA256 = Regex("^[0-9a-f]{64}$")
    }
}

/** The original's `AppUpdateInfo`: the newest release the manifest describes. */
data class AppUpdate(
    val version: String,
    val build: Int?,
    val tag: String,
    val notes: String,
    val assets: List<UpdateAsset>,
    val channel: UpdateChannel = UpdateChannel.Stable,
    val published: Long? = null,
) {
    /** The APK built for the first ABI the device runs, else the universal one (the original's `resolveApk`). */
    fun apkFor(abis: List<String>): UpdateAsset? =
        abis.firstNotNullOfOrNull { abi -> assets.firstOrNull { it.name.endsWith("-$abi.apk") } }
            ?: assets.firstOrNull { it.name.endsWith("-universal.apk") }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** A manifest with no version is ignored whole; any other missing field takes the original's default. */
        fun parse(text: String): AppUpdate? {
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
            val version = root.string("version")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val build = root["build"]?.jsonPrimitive?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
            val tag = root.string("tag")?.trim()?.takeIf { it.isNotEmpty() } ?: "v$version"
            val assets = runCatching { root["assets"]?.jsonArray }.getOrNull().orEmpty().mapNotNull { entry ->
                val asset = runCatching { entry.jsonObject }.getOrNull() ?: return@mapNotNull null
                val name = asset.string("name")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val url = asset.string("url")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                UpdateAsset(
                    name = name,
                    url = url,
                    size = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                    sha256 = asset.string("sha256")?.trim()?.lowercase().orEmpty(),
                )
            }
            val published = root.string("published")?.toLongOrNull()?.takeIf { it > 0 }
            return AppUpdate(version, build, tag, root.string("notes")?.trim().orEmpty(), assets, published = published)
        }

        /** Newer by version, or by build when the versions are equal — the original's `_isNewer`. */
        fun isNewer(currentVersion: String, currentBuild: Int?, remote: AppUpdate): Boolean {
            val compared = compareVersions(remote.version, currentVersion)
            if (compared != 0) return compared > 0
            return remote.build != null && currentBuild != null && remote.build > currentBuild
        }

        fun compareVersions(a: String, b: String): Int {
            val left = parts(a)
            val right = parts(b)
            for (i in 0 until maxOf(left.size, right.size)) {
                val x = left.getOrElse(i) { 0 }
                val y = right.getOrElse(i) { 0 }
                if (x != y) return x.compareTo(y)
            }
            return 0
        }

        private fun parts(version: String) = version.substringBefore('-').split('.').map { it.trim().toIntOrNull() ?: 0 }

        private fun JsonObject.string(key: String): String? =
            runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()
    }
}
