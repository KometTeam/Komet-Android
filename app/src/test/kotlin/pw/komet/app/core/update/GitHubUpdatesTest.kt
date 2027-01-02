package pw.komet.app.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdatesTest {
    private val downloads = "https://github.com/KometTeam/Komet-Android/releases/download"
    private val beta = "$downloads/v0.7.0-beta.123/update.json"
    private val stable = "$downloads/v0.7.0/update.json"

    private fun release(url: String, draft: Boolean = false, prerelease: Boolean = false, date: String = "") = """
        {"draft":$draft,"prerelease":$prerelease,"published_at":"$date","assets":[
          {"name":"some.apk"},{"name":"update.json","browser_download_url":"$url"}
        ]}
    """

    @Test
    fun newestPublishedManifestInGitHubOrderWinsRegardlessOfPrereleaseFlag() {
        val early = """${release(beta, draft = true)},{"draft":false,"assets":[]},null,{"assets":false}"""
        val test = release(beta, prerelease = true)
        val normal = release(stable)
        assertEquals(beta, GitHubUpdates.parse("[$early,$test,$normal]")?.manifest)
        assertEquals(stable, GitHubUpdates.parse("[$early,$normal,$test]")?.manifest)
        assertNull(GitHubUpdates.parse("[$early]")?.manifest)
    }

    @Test
    fun datesComeFromPublishedReleasesAndTheStableFallbackDoesNotRequireAManifest() {
        val test = release(beta, prerelease = true, date = "2024-01-02T03:04:05Z")
        val normal = """{"draft":false,"prerelease":false,"published_at":"2024-01-01T00:00:00Z"}"""
        val draft = release(stable, draft = true, date = "2024-01-03T00:00:00Z")
        val result = GitHubUpdates.parse("[$normal,$draft,$test]")
        assertEquals(1704164645000L, result?.published)
        assertEquals(1704067200000L, result?.stablePublished)
        assertEquals(beta, result?.manifest)
        val later = release(stable, date = "2024-01-04T00:00:00Z")
        val updated = GitHubUpdates.parse("[$test,$later]")
        assertEquals(stable, updated?.manifest)
        assertEquals(updated?.published, updated?.stablePublished)
        assertNull(GitHubUpdates.parse("[${release(beta, date = "bad")}]")?.published)
    }

    @Test
    fun noManifestFromMalformedDataOrAnUntrustedAsset() {
        assertNull(GitHubUpdates.parse("not json"))
        assertNull(GitHubUpdates.parse("{}"))
        assertNull(GitHubUpdates.parse("[${release("https://elsewhere.example/update.json")}]")?.manifest)
        assertNull(GitHubUpdates.parse("[${release("$downloads/v0.7.0/file.apk")}]")?.manifest)
    }

    @Test
    fun betaOnlyAcceptsSizedHashedAssetsFromThisRepositoryEvenWithoutAStableUrl() {
        val file = "komet-0.7.0-beta.123-arm64-v8a.apk"
        val apk = UpdateAsset(file, "$downloads/v0.7.0-beta.123/$file", 100, "b".repeat(64))
        val cdn = "https://cdn.example"
        assertTrue(apk.trustworthy("", UpdateChannel.Beta))
        assertFalse(apk.trustworthy(cdn))
        assertFalse(apk.copy(size = 0).trustworthy("", UpdateChannel.Beta))
        assertFalse(apk.copy(sha256 = "").trustworthy("", UpdateChannel.Beta))
        listOf(
            "$cdn/file.apk",
            apk.url.replace("https:", "http:"),
            apk.url.replace("github.com", "github.com.example"),
            apk.url.replace("github.com", "attacker@github.com"),
            apk.url.replace("KometTeam", "another"),
            apk.url.replace("download/", "download-other/"),
            apk.url.replace("download/", "download/../"),
            apk.url.replace("download/", "download/%2e%2e/"),
            "https://release-assets.githubusercontent.com/abc",
        ).forEach { url -> assertFalse(url, apk.copy(url = url).trustworthy(cdn, UpdateChannel.Beta)) }
    }

    @Test
    fun onlyHttpsGitHubAssetHostsCanReceiveRedirects() {
        assertTrue(GitHubUpdates.isAssetRedirect("https://release-assets.githubusercontent.com/a?sig=123"))
        assertTrue(GitHubUpdates.isAssetRedirect("https://objects.githubusercontent.com/x"))
        assertFalse(GitHubUpdates.isAssetRedirect("http://objects.githubusercontent.com/x"))
        assertFalse(GitHubUpdates.isAssetRedirect("https://objects.githubusercontent.com.example/x"))
        assertFalse(GitHubUpdates.isAssetRedirect("https://github.com/elsewhere"))
        assertFalse(GitHubUpdates.isAssetRedirect("https://user@release-assets.githubusercontent.com/x"))
    }
}
