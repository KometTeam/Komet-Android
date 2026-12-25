package pw.komet.app.frontend.stories

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.PreviewActivity
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pw.komet.app.data.stories.StoryOwner
import pw.komet.app.data.stories.StoryPreview
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class StoryCellInteractionTest {
    @Test
    fun emptyAvatarAndItsPlusBothCreate() {
        checkTaps(totalCount = 0, expected = listOf("create", "create"))
    }

    @Test
    fun activeAvatarOpensViewerAndItsPlusCreates() {
        checkTaps(totalCount = 2, expected = listOf("view", "create"))
    }

    private fun checkTaps(totalCount: Int, expected: List<String>) {
        val ring = StoryPreview(StoryOwner(42), totalCount = totalCount)
        val events = mutableListOf<String>()
        val actions = StoryRowActions(
            onCreate = { events.add("create") },
            onOpen = { assertEquals(ring, it); events.add("view") },
            onWrite = {}, onProfile = {}, onHide = {},
        )
        val laidOut = CountDownLatch(1)
        var origin = Offset.Zero
        ActivityScenario.launch(PreviewActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Box(Modifier.onGloballyPositioned { origin = it.positionInWindow(); laidOut.countDown() }) {
                                    StoryCell(ring, own = true, look = StoryOwnerLook("QA", null), actions = actions)
                                }
                            }
                        }
                    }
                }
            }
            assertTrue("The story cell was laid out", laidOut.await(5, TimeUnit.SECONDS))
            scenario.onActivity { activity ->
                // Tap the centres of the 62 dp avatar and its 24 dp badge.
                for (coordinate in listOf(31f, 50f)) {
                    val delta = coordinate * activity.resources.displayMetrics.density
                    val downTime = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, origin.x + delta, origin.y + delta, 0)
                        event.source = InputDevice.SOURCE_TOUCHSCREEN
                        try {
                            activity.dispatchTouchEvent(event)
                        } finally {
                            event.recycle()
                        }
                    }
                }
                assertEquals(expected, events)
            }
        }
    }
}
