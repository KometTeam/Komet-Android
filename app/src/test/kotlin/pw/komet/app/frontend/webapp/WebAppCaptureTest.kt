package pw.komet.app.frontend.webapp

import android.app.Activity
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class WebAppCaptureTest {
    @Test
    fun overlappingPagesRestoreTheOriginalFlagOnlyWhenTheLastProtectedPageLeaves() {
        Robolectric.buildActivity(Activity::class.java).setup().use { activity ->
            val window = activity.get().window
            fun secure() = window.attributes.flags and FLAG_SECURE != 0
            assertFalse(secure())
            WebAppCapture.protect(window)
            WebAppCapture.protect(window)
            WebAppCapture.release(window)
            assertTrue(secure())
            WebAppCapture.release(window)
            assertFalse(secure())
            window.addFlags(FLAG_SECURE)
            WebAppCapture.protect(window)
            WebAppCapture.release(window)
            assertTrue(secure())
        }
    }
}
