package pw.komet.app.core.update

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class UpdateCheckerTest {
    @Test
    fun betaIsOptInAndOnlyChangingChannelsClearsTheInterval() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("komet_update", Context.MODE_PRIVATE)
        val last = "update_last_check_ms"
        assertEquals(UpdateChannel.Stable, UpdateChecker.channel(context))
        prefs.edit { putLong(last, 123) }
        UpdateChecker.select(context, UpdateChannel.Stable)
        assertEquals(123, prefs.getLong(last, 0))
        UpdateChecker.select(context, UpdateChannel.Beta)
        assertEquals(UpdateChannel.Beta, UpdateChecker.channel(context))
        assertFalse(prefs.contains(last))
        prefs.edit { putLong(last, 456) }
        UpdateChecker.select(context, UpdateChannel.Stable)
        assertEquals(UpdateChannel.Stable, UpdateChecker.channel(context))
        assertFalse(prefs.contains(last))
    }
}
