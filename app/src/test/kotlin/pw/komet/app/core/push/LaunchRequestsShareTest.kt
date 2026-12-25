package pw.komet.app.core.push

import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.BuildConfig

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class LaunchRequestsShareTest {
    private fun share(vararg uris: Uri): Intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "*/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris.toList()))
    }

    @Test
    fun onlyAnotherAppsContentIsTaken() {
        val foreign = Uri.parse("content://com.example.gallery/photo/1")
        LaunchRequests.accept(
            share(
                foreign,
                Uri.parse("file:///data/data/${BuildConfig.APPLICATION_ID}/databases/komet.db"),
                Uri.parse("content://${BuildConfig.APPLICATION_ID}.files/open/1/secret.pdf"),
            ),
        )

        assertEquals(listOf(foreign), LaunchRequests.share.value?.items?.map { it.uri })
    }

    @Test
    fun aShareOfOnlyKometsOwnFilesIsDropped() {
        LaunchRequests.accept(share(Uri.parse("content://${BuildConfig.APPLICATION_ID}.files/outbox-media/1.bin")))

        assertNull(LaunchRequests.share.value?.items?.firstOrNull { it.uri.authority?.startsWith(BuildConfig.APPLICATION_ID) == true })
    }
}
