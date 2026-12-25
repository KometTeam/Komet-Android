package pw.komet.app.frontend.widgets

import android.graphics.Bitmap
import android.graphics.Color.blue
import android.graphics.Color.red
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.PreviewActivity
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.roundToInt
import pw.komet.app.core.config.AppearanceConfig
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ButtonRevealTest {
    @Test
    fun gestureRevealsTheButtonAtItsCurrentPositionAndCanBeCancelledOrCompleted() {
        var source by mutableStateOf<Rect?>(null)
        withScene { scenario, navigator, viewport, screenOffset ->
            val right = viewport.topLeft + Offset(viewport.width * 0.85f, viewport.height * 0.85f)
            val left = viewport.topLeft + Offset(viewport.width * 0.15f, viewport.height * 0.85f)
            val rightPixel = right + screenOffset
            val leftPixel = left + screenOffset
            val width = viewport.width
            scenario.onActivity {
                source = Rect(right, 12f)
                navigator.pushFromButton("Search", { source }) { Box(Modifier.fillMaxSize().background(Color.Blue)) }
            }
            awaitColors(rightPixel, leftPixel, rightIsBlue = true, leftIsBlue = true)
            awaitSettled(scenario) { navigator.canSwipe && navigator.progress.value == 1f }

            scenario.onActivity { navigator.swipeX = width * 0.96f }
            awaitColors(rightPixel, leftPixel, rightIsBlue = true, leftIsBlue = false)
            scenario.onActivity { source = Rect(left, 12f) }
            awaitColors(rightPixel, leftPixel, rightIsBlue = false, leftIsBlue = true)
            scenario.onActivity { source = null }
            awaitColors(rightPixel, leftPixel, rightIsBlue = true, leftIsBlue = false)

            scenario.onActivity { navigator.settleSwipe(width, leave = false) }
            awaitColors(rightPixel, leftPixel, rightIsBlue = true, leftIsBlue = true)
            awaitSettled(scenario) { navigator.canSwipe && navigator.swipeX == 0f }
            scenario.onActivity {
                navigator.swipeX = width * 0.6f
                navigator.settleSwipe(width, leave = true)
            }
            awaitColors(rightPixel, leftPixel, rightIsBlue = false, leftIsBlue = false)
            awaitSettled(scenario) { !navigator.canPop }
        }
    }

    @Test
    fun recorderExpandsFromTheAvatarAndReturnsToIt() {
        val clock = BroadcastFrameClock()
        val normalSpeed = object : MotionDurationScale { override val scaleFactor = 1f }
        withScene(clock + normalSpeed) { scenario, navigator, viewport, screenOffset ->
            val motionWasEnabled = AppearanceConfig.motion
            if (!motionWasEnabled) scenario.onActivity { AppearanceConfig.chooseMotion(true) }
            try {
                var frame = 0L
                fun advance(millis: Long) {
                    awaitSettled(scenario) { clock.hasAwaiters }
                    frame += millis * 1_000_000L
                    scenario.onActivity { clock.sendFrame(frame) }
                }
                fun point(x: Float, y: Float) = viewport.topLeft + Offset(viewport.width * x, viewport.height * y)

                val avatar = Rect(point(0.15f, 0.15f), viewport.minDimension * 0.05f)
                val avatarPixel = avatar.center + screenOffset
                val revealedPoint = point(0.27f, 0.27f) + screenOffset
                // A circular search reveal also paints above the avatar here. The recorder's
                // rounded rectangle grows toward the screen edges and still leaves this point clear.
                val aboveAvatar = point(0.15f, 0.035f) + screenOffset
                awaitColors(revealedPoint, aboveAvatar, rightIsBlue = false, leftIsBlue = false)
                scenario.onActivity {
                    navigator.pushRecorder("StoryComposer", { avatar }) { Box(Modifier.fillMaxSize().background(Color.Blue)) }
                }
                advance(16)
                advance(15)
                awaitColors(avatarPixel, revealedPoint, rightIsBlue = true, leftIsBlue = false)
                advance(60)
                awaitColors(revealedPoint, aboveAvatar, rightIsBlue = true, leftIsBlue = false)
                advance(300)
                awaitSettled(scenario) { navigator.canSwipe && navigator.progress.value == 1f }
                awaitColors(revealedPoint, aboveAvatar, rightIsBlue = true, leftIsBlue = true)

                scenario.onActivity { navigator.swipeX = viewport.width * 0.75f }
                awaitColors(revealedPoint, aboveAvatar, rightIsBlue = true, leftIsBlue = false)
                scenario.onActivity { navigator.settleSwipe(viewport.width, leave = false) }
                advance(16)
                advance(400)
                awaitSettled(scenario) { navigator.canSwipe && navigator.swipeX == 0f }
                awaitColors(revealedPoint, aboveAvatar, rightIsBlue = true, leftIsBlue = true)

                scenario.onActivity { navigator.pop() }
                advance(16)
                advance(225)
                awaitColors(revealedPoint, aboveAvatar, rightIsBlue = true, leftIsBlue = false)
                advance(60)
                awaitColors(avatarPixel, revealedPoint, rightIsBlue = true, leftIsBlue = false)
                advance(300)
                awaitSettled(scenario) { !navigator.canPop }
                awaitColors(revealedPoint, aboveAvatar, rightIsBlue = false, leftIsBlue = false)
            } finally {
                if (!motionWasEnabled) scenario.onActivity { AppearanceConfig.chooseMotion(false) }
            }
        }
    }

    private fun withScene(
        navigationContext: CoroutineContext = EmptyCoroutineContext,
        test: (ActivityScenario<PreviewActivity>, ScreenNavigator, Rect, Offset) -> Unit,
    ) {
        lateinit var navigator: ScreenNavigator
        var viewport = Rect.Zero
        var screenOffset = Offset.Zero
        val laidOut = CountDownLatch(1)
        ActivityScenario.launch(PreviewActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        val scope = rememberCoroutineScope { navigationContext }
                        navigator = remember(scope) { ScreenNavigator(scope) }
                        val rootView = LocalView.current
                        // Deliberately offset the navigator from the root that reports the button's bounds.
                        Box(Modifier.fillMaxSize().padding(24.dp)) {
                            Box(Modifier.fillMaxSize().onGloballyPositioned {
                                viewport = Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat()))
                                val location = IntArray(2)
                                rootView.getLocationOnScreen(location)
                                screenOffset = Offset(location[0].toFloat(), location[1].toFloat())
                                laidOut.countDown()
                            }) {
                                ScreenNavigatorHost(navigator) { Box(Modifier.fillMaxSize().background(Color.Red)) }
                            }
                        }
                    }
                }
            }
            assertTrue("The navigator is laid out", laidOut.await(5, TimeUnit.SECONDS))
            test(scenario, navigator, viewport, screenOffset)
        }
    }

    private fun awaitSettled(scenario: ActivityScenario<PreviewActivity>, condition: () -> Boolean) {
        val timeout = SystemClock.uptimeMillis() + 5_000
        do {
            var ready = false
            scenario.onActivity { ready = condition() }
            if (ready) return
            SystemClock.sleep(16)
        } while (SystemClock.uptimeMillis() < timeout)
        fail("The navigation transition did not settle")
    }

    private fun awaitColors(right: Offset, left: Offset, rightIsBlue: Boolean, leftIsBlue: Boolean) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val timeout = SystemClock.uptimeMillis() + 5_000
        do {
            val captured = automation.takeScreenshot() ?: continue
            val screenshot = if (captured.config == Bitmap.Config.ARGB_8888) captured else {
                captured.copy(Bitmap.Config.ARGB_8888, false).also { captured.recycle() }
            }
            try {
                fun matches(point: Offset, isBlue: Boolean): Boolean {
                    val pixel = screenshot.getPixel(point.x.roundToInt(), point.y.roundToInt())
                    return if (isBlue) blue(pixel) > red(pixel) + 100 else red(pixel) > blue(pixel) + 100
                }
                if (matches(right, rightIsBlue) && matches(left, leftIsBlue)) return
            } finally {
                screenshot.recycle()
            }
            SystemClock.sleep(16)
        } while (SystemClock.uptimeMillis() < timeout)
        fail("Expected blue at right = $rightIsBlue, blue at left = $leftIsBlue")
    }
}
