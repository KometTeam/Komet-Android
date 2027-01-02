package pw.komet.app.core.update

import java.time.Instant
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {
    private val manifest = """
        {"version":"0.2.0","build":61,"notes":" Fixes ",
         "assets":[
           {"name":"komet-0.2.0-arm64-v8a.apk","url":"https://x/0.2.0/a.apk","size":10,"sha256":"AB"},
           {"name":"komet-0.2.0-universal.apk","url":"https://x/0.2.0/u.apk","size":20},
           {"name":"","url":"https://x/bad"}
         ]}
    """.trimIndent()

    @Test
    fun aManifestIsReadWithItsDefaults() {
        val update = AppUpdate.parse(manifest)!!
        assertEquals("0.2.0", update.version)
        assertEquals(61, update.build)
        assertEquals("v0.2.0", update.tag)
        assertEquals("Fixes", update.notes)
        assertNull(update.published)
        assertEquals(2, update.assets.size)
        assertEquals("ab", update.assets[0].sha256)
    }

    @Test
    fun publishedIsOptionalEpochMilliseconds() {
        assertEquals(1704067200000L, AppUpdate.parse("""{"version":"1","published":1704067200000}""")?.published)
        assertNull(AppUpdate.parse("""{"version":"1","published":"invalid"}""")?.published)
    }

    @Test
    fun elapsedDaysCountLocalMidnightsEvenAcrossDaylightSavingTransitions() {
        val zone = TimeZone.getTimeZone("America/New_York")
        fun days(from: String, to: String) = releaseAgeDays(
            Instant.parse(from).toEpochMilli(), Instant.parse(to).toEpochMilli(), zone,
        )
        assertEquals(0, days("2024-01-01T23:59:00Z", "2024-01-02T00:01:00Z"))
        assertEquals(1, days("2024-01-02T04:59:00Z", "2024-01-02T05:01:00Z"))
        assertEquals(1, days("2024-03-10T05:00:00Z", "2024-03-11T04:00:00Z"))
        assertEquals(0, days("2024-11-03T04:00:00Z", "2024-11-04T04:30:00Z"))
        assertEquals(12, days("2023-12-27T12:00:00Z", "2024-01-08T12:00:00Z"))
        assertNull(releaseAgeDays(null, 100, zone))
        assertNull(releaseAgeDays(200, 100, zone))
    }

    @Test
    fun aManifestWithoutAVersionIsIgnored() {
        assertNull(AppUpdate.parse("""{"build":3}"""))
        assertNull(AppUpdate.parse("not json"))
    }

    @Test
    fun theDevicesAbiWinsAndTheUniversalApkCatchesTheRest() {
        val update = AppUpdate.parse(manifest)!!
        assertEquals("komet-0.2.0-arm64-v8a.apk", update.apkFor(listOf("arm64-v8a", "armeabi-v7a"))!!.name)
        assertEquals("komet-0.2.0-universal.apk", update.apkFor(listOf("x86_64"))!!.name)
    }

    @Test
    fun newerIsByVersionThenByBuild() {
        val update = AppUpdate.parse(manifest)!!
        assertTrue(AppUpdate.isNewer("0.1.9", 100, update))
        assertFalse(AppUpdate.isNewer("0.10.0", 1, update))
        assertTrue(AppUpdate.isNewer("0.2.0", 60, update))
        assertFalse(AppUpdate.isNewer("0.2.0", 61, update))
        assertFalse(AppUpdate.isNewer("0.2.0", null, update))
        assertEquals(0, AppUpdate.compareVersions("1.2", "1.2.0"))
    }

    @Test
    fun betaSuffixNeverOutranksTheNumericVersionOrTheBuild() {
        val stable = AppUpdate.parse(manifest)!!
        val beta = stable.copy(version = "0.2.0-beta.62", build = 62)
        assertTrue(AppUpdate.isNewer(stable.version, stable.build, beta))
        assertFalse(AppUpdate.isNewer(beta.version, beta.build, stable))
        assertFalse(AppUpdate.isNewer("0.2.0-beta.61", 61, stable))
        assertTrue(AppUpdate.isNewer("0.2.0-beta.60", 60, stable))
        assertFalse(AppUpdate.isNewer("0.3.0", 1, beta))
        assertTrue(AppUpdate.isNewer("0.2.0-beta.9", 9, beta))
        assertEquals(0, AppUpdate.compareVersions(beta.version, stable.version))
    }

    @Test
    fun onlyAPackageWithItsHashAndSizeFromTheUpdateHostIsInstalled() {
        val home = "https://cdn.komet.pw/prefix"
        val hash = "a".repeat(64)
        fun asset(url: String = "https://cdn.komet.pw/prefix/0.5.0/komet-arm64-v8a.apk", size: Long = 10, sha: String = hash) =
            UpdateAsset("komet-arm64-v8a.apk", url, size, sha)

        assertTrue(asset().trustworthy(home))
        assertFalse(asset(sha = "").trustworthy(home))
        assertFalse(asset(sha = "xyz").trustworthy(home))
        assertFalse(asset(size = 0).trustworthy(home))
        assertFalse(asset(url = "http://cdn.komet.pw/prefix/a.apk").trustworthy(home))
        assertFalse(asset(url = "https://elsewhere.example/a.apk").trustworthy(home))
    }
}
