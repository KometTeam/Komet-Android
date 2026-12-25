package pw.komet.app.data.media

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The gallery only exists on a device: MediaStore is the thing under test. Paging is the
 * part worth pinning — the query re-runs per page, so a wrong seek silently repeats or
 * skips rows rather than failing.
 */
@RunWith(AndroidJUnit4::class)
class GallerySourceTest {
    @get:Rule
    val permission: GrantPermissionRule = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        GrantPermissionRule.grant(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
    } else {
        GrantPermissionRule.grant(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val source: GallerySource get() = GallerySource(context)

    @Test
    fun aFullGrantReadsAsGranted() {
        assertEquals(GalleryAccess.Granted, GalleryPermissions.current(context))
    }

    @Test
    fun theRequestedSetMatchesTheApiLevel() {
        val required = GalleryPermissions.required.toList()
        when {
            Build.VERSION.SDK_INT >= 34 -> {
                assertEquals(3, required.size)
                assertTrue(required.any { it.endsWith("READ_MEDIA_VISUAL_USER_SELECTED") })
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> assertEquals(2, required.size)
            else -> assertEquals(listOf(Manifest.permission.READ_EXTERNAL_STORAGE), required)
        }
    }

    @Test
    fun pagesTileTheSameOrderWithoutRepeatingOrSkipping() = runBlocking {
        val whole = source.page(0, 10)
        assumeTrue("needs at least 6 gallery items", whole.items.size >= 6)

        val first = source.page(0, 3)
        val second = source.page(3, 3)

        assertEquals(whole.items.take(3).map { it.id }, first.items.map { it.id })
        assertEquals(whole.items.drop(3).take(3).map { it.id }, second.items.map { it.id })
        assertTrue((first.items.map { it.id } intersect second.items.map { it.id }.toSet()).isEmpty())
    }

    @Test
    fun everyRowIsIdentifiedAndAddressedByItsOwnCollection() = runBlocking {
        val page = source.page(0, 40)
        assumeTrue("needs a non-empty gallery", page.items.isNotEmpty())

        assertEquals(
            "MediaStore ids must be unique within a page",
            page.items.size,
            page.items.map { it.id }.toSet().size,
        )
        page.items.forEach { item ->
            val address = item.uri.toString()
            assertTrue(address, address.endsWith("/${item.id}"))
            if (item.isVideo) {
                assertTrue("a video must come from the video collection: $address", "/video/" in address)
            } else {
                assertTrue("a photo must come from the images collection: $address", "/images/" in address)
                assertEquals("a photo has no duration", 0L, item.durationMs)
            }
        }
    }

    @Test
    fun anOffsetPastTheEndIsAnEmptyLastPage() = runBlocking {
        val far = source.page(1_000_000, 10)
        assertTrue(far.items.isEmpty())
        assertFalse(far.hasMore)
    }

    @Test
    fun hasMoreIsFalseOnceThePageReachesTheEnd() = runBlocking {
        val all = source.page(0, 10_000)
        assumeTrue("needs a non-empty gallery", all.items.isNotEmpty())
        assertFalse("a page holding everything has no more", all.hasMore)
    }

    @Test
    fun aThumbnailComesBackForEveryKind() = runBlocking {
        val page = source.page(0, 40)
        assumeTrue("needs a non-empty gallery", page.items.isNotEmpty())
        val loader = GalleryImageLoader.get(context)
        val sample = listOfNotNull(
            page.items.firstOrNull { !it.isVideo },
            page.items.firstOrNull { it.isVideo },
        )
        assumeTrue("needs at least one item", sample.isNotEmpty())

        sample.forEach { item ->
            val request = coil.request.ImageRequest.Builder(context)
                .data(GalleryThumbnail(item.id, item.uri, item.isVideo))
                .build()
            val result = loader.execute(request)
            assertTrue(
                "no thumbnail for ${if (item.isVideo) "video" else "photo"} ${item.uri}",
                result is coil.request.SuccessResult,
            )
        }
    }
}
