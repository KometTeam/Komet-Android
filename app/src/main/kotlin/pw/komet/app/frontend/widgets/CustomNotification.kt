package pw.komet.app.frontend.widgets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay

val LocalShowNotification = staticCompositionLocalOf<(String) -> Unit> { {} }

/** Clear of the bottom navigation pill, the original's `minBottom` + band. */
private val UndoBottomOffset = 92.dp

private class NotificationItem(val id: Long, val message: String)

/**
 * [bottomPadding] lets a host that lives in its own window — a bottom sheet, which the
 * app-wide host sits underneath — keep its pills clear of its own bottom bar. A sheet that
 * wraps its content passes a [modifier] that does not fill the screen.
 */
@Composable
fun NotificationHost(bottomPadding: Dp = 60.dp, modifier: Modifier = Modifier.fillMaxSize(), content: @Composable () -> Unit) {
    val items = remember { mutableStateListOf<NotificationItem>() }
    val counter = remember { AtomicLong(0) }
    val show: (String) -> Unit = remember {
        { message -> items.add(NotificationItem(counter.incrementAndGet(), message)) }
    }
    var undo by remember { mutableStateOf<PendingUndo?>(null) }
    val showUndo = remember {
        ShowUndo { message, onCommit, onUndo ->
            undo?.commit()
            undo = PendingUndo(counter.incrementAndGet(), message, onCommit, onUndo)
        }
    }
    Box(modifier = modifier) {
        CompositionLocalProvider(LocalShowNotification provides show, LocalShowUndo provides showUndo) {
            content()
        }
        undo?.let { pending ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = UndoBottomOffset),
            ) {
                key(pending.id) {
                    UndoToast(pending) { if (undo === pending) undo = null }
                }
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            for (item in items.toList()) {
                key(item.id) {
                    NotificationBubble(item.message) { items.remove(item) }
                }
            }
        }
    }
}

@Composable
private fun NotificationBubble(message: String, onExpired: () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        visible = true
        delay(2300)
        visible = false
        delay(300)
        onExpired()
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(300)),
        exit = fadeOut(tween(300)),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 8.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHighest,
                    RoundedCornerShape(50),
                )
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.W500,
            )
        }
    }
}
