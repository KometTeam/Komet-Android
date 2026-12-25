package pw.komet.app.frontend.chats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pw.komet.app.core.config.ChatPreferences
import pw.komet.app.frontend.widgets.NavEaseOutQuint

/**
 * "Hide tabs while scrolling" (deviation, the owner's; the original's bar stays put): the bottom
 * bar and the button above it follow the chat list as it moves — down takes them away by as much
 * as the list went, up brings them back — and once the list comes to rest they settle on the
 * nearer side over 300 ms on EASE_OUT_QUINT, so a nudge of the list never throws the bar off at
 * once. [distance] is how far the list must go to take the bar away whole (its height and the
 * inset under it, set by the shell). [progress] is 0 shown, 1 gone, read in graphics layers only.
 */
class NavAutoHide(private val scope: CoroutineScope) {
    val progress = Animatable(0f)
    var distance = 1f

    fun show() {
        scope.launch { progress.animateTo(0f, tween(DURATION_MILLIS, easing = NavEaseOutQuint)) }
    }

    private fun settle() {
        val target = if (progress.value >= 0.5f) 1f else 0f
        if (progress.value == target) return
        scope.launch { progress.animateTo(target, tween(DURATION_MILLIS, easing = NavEaseOutQuint)) }
    }

    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (!ChatPreferences[ChatPreferences.Flag.HIDE_NAV_ON_SCROLL] || consumed.y == 0f) return Offset.Zero
            val next = (progress.value - consumed.y / distance.coerceAtLeast(1f)).coerceIn(0f, 1f)
            scope.launch { progress.snapTo(next) }
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (ChatPreferences[ChatPreferences.Flag.HIDE_NAV_ON_SCROLL]) settle()
            return Velocity.Zero
        }
    }

    private companion object {
        const val DURATION_MILLIS = 300
    }
}
