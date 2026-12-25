package pw.komet.app.frontend.stories

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.PreviewActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pw.komet.app.R
import pw.komet.app.data.stories.StoryAudience

@RunWith(AndroidJUnit4::class)
class StoryPublishDurationTest {
    @Test
    fun durationsExpandBelowTheirRowAndCollapseAfterSelection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val duration = context.getString(R.string.story_share_duration)
        val publish = context.getString(R.string.story_composer_publish)
        val hours = listOf(6, 12, 24, 48).map { context.getString(R.string.story_publish_hours, it) }

        ActivityScenario.launch(PreviewActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        var selectedHours by remember { mutableIntStateOf(24) }
                        StoryPublishSheet(
                            audience = StoryAudience.Contacts, hours = selectedHours, exclusionLabel = null,
                            exclusionsEnabled = false, busy = false, loadingConfig = false,
                            awaitingConfirmation = false, publishEnabled = true, error = null,
                            onAudience = {}, onLifetime = { selectedHours = it }, onExclusions = {},
                            onPublish = {}, onDismiss = {},
                        )
                    }
                }
            }
            val initial = awaitSheet("The collapsed row shows the initial 24-hour duration") {
                it.label(duration) != null && it.label(hours[2]) != null && it.label(hours[0]) == null
            }
            click(initial.label(duration)!!)
            val expanded = awaitSheet("All duration options fit between the duration row and Publish in reading order") { nodes ->
                // The selected duration also occurs in the header. Take its lower occurrence inside the list.
                val order = (listOf(duration) + hours + publish).map { label ->
                    nodes.filter { it.hasLabel(label) }.map { it.bounds() }.maxByOrNull { it.top }
                        ?: return@awaitSheet false
                }
                order.all { !it.isEmpty } && order.zipWithNext().all { (above, below) -> above.bottom <= below.top }
            }
            click(expanded.label(hours[0])!!)
            awaitSheet("Selecting six hours updates the summary and collapses the choices") {
                it.label(duration) != null && it.label(hours[0]) != null && it.label(hours[2]) == null && it.label(publish) != null
            }
        }
    }

    private fun AccessibilityNodeInfo.hasLabel(value: String) = text?.contains(value) == true
    private fun List<AccessibilityNodeInfo>.label(value: String) = firstOrNull { it.hasLabel(value) }
    private fun AccessibilityNodeInfo.bounds() = Rect().also(::getBoundsInScreen)

    private fun click(label: AccessibilityNodeInfo) {
        val target = generateSequence(label) { it.parent }.first { it.isClickable }
        assertTrue(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun awaitSheet(
        description: String,
        condition: (List<AccessibilityNodeInfo>) -> Boolean,
    ): List<AccessibilityNodeInfo> {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            val nodes = mutableListOf<AccessibilityNodeInfo>()
            fun visit(node: AccessibilityNodeInfo) {
                if (node.isVisibleToUser) nodes += node
                for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
            }
            automation.rootInActiveWindow?.let(::visit)
            if (condition(nodes)) return nodes
            SystemClock.sleep(32)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(description)
    }
}
