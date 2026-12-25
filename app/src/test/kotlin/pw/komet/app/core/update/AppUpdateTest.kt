package pw.komet.app.core.update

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
        assertEquals(2, update.assets.size)
        assertEquals("ab", update.assets[0].sha256)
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
