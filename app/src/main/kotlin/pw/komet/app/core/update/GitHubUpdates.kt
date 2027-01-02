package pw.komet.app.core.update

import java.net.URI
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

internal object GitHubUpdates {
    private const val REPOSITORY = "KometTeam/Komet-Android"
    const val RELEASES = "https://api.github.com/repos/$REPOSITORY/releases?per_page=10"
    private const val DOWNLOAD = "/$REPOSITORY/releases/download/"
    private val assetPath = Regex("""${DOWNLOAD}v[0-9][A-Za-z0-9.-]*/[A-Za-z0-9_-][A-Za-z0-9_.-]*""")

    private data class Release(val manifest: String?, val published: Long?, val stable: Boolean)

    data class Latest(val manifest: String?, val published: Long?, val stablePublished: Long?)

    fun parse(text: String): Latest? {
        val releases = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonArray ?: return null
        val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }
        val publishedReleases = releases.mapNotNull { entry ->
            val release = entry as? JsonObject ?: return@mapNotNull null
            if ((release["draft"] as? JsonPrimitive)?.booleanOrNull != false) return@mapNotNull null
            val assets = release["assets"] as? JsonArray
            val timestamp = (release["published_at"] as? JsonPrimitive)?.contentOrNull
            val published = timestamp?.let {
                val position = ParsePosition(0)
                utc.parse(it, position)?.time?.takeIf { position.index == timestamp.length }
            }
            Release(
                manifest = assets?.firstNotNullOfOrNull(::manifestUrl),
                published = published,
                stable = (release["prerelease"] as? JsonPrimitive)?.booleanOrNull == false,
            )
        }.sortedByDescending { it.published }
        val newest = publishedReleases.firstOrNull { it.manifest != null } ?: publishedReleases.firstOrNull() ?: return null
        return Latest(newest.manifest, newest.published, publishedReleases.firstOrNull { it.stable }?.published)
    }

    private fun manifestUrl(entry: JsonElement): String? {
        val asset = entry as? JsonObject ?: return null
        if ((asset["name"] as? JsonPrimitive)?.contentOrNull != "update.json") return null
        val url = (asset["browser_download_url"] as? JsonPrimitive)?.contentOrNull ?: return null
        return url.takeIf { isReleaseAsset(it) && URI(it).rawPath.endsWith("/update.json") }
    }

    fun isReleaseAsset(url: String): Boolean {
        val address = runCatching { URI(url) }.getOrNull() ?: return false
        return address.scheme == "https" && address.rawAuthority.equals("github.com", ignoreCase = true) &&
            assetPath.matches(address.rawPath)
    }

    fun isAssetRedirect(url: String): Boolean {
        val address = runCatching { URI(url) }.getOrNull() ?: return false
        return address.scheme == "https" && when (address.rawAuthority?.lowercase()) {
            "release-assets.githubusercontent.com", "objects.githubusercontent.com" -> true
            else -> false
        }
    }
}
