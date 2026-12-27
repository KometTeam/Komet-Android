package pw.komet.app.frontend.chats

import pw.komet.app.frontend.widgets.TraceOverlay
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.lock.fillScreen
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.rememberScreenViewModelStoreOwner

private val MaxCardWidth = 520.dp
private val MaxCardHeight = 680.dp
private val EaseOutQuint = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
private const val MOTION_MILLIS = 200

/**
 * The original's `showChatPreview`, opened by a long press on a chat's avatar: the chat itself,
 * live but read-only — nothing is marked as read, there is no composer and a tap anywhere on it
 * opens the chat — in a 20 dp card, with "Mark as read" (while it has unread messages) and
 * "Open" under it. The card grows in as Telegram's preview fragments do (`ActionBarLayout`:
 * 0.9 → 1 and transparent → opaque over 200 ms on EASE_OUT_QUINT) and leaves the same way;
 * deviation: the chats under it are dimmed, not blurred.
 */
@Composable
fun ChatPreviewCard(
    chat: ChatPreview?,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (chat == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val actions = rememberChatListActions()
    val targets = listOf(chat)
    val readAction = ChatReadAction.forChats(targets)
    val scope = rememberCoroutineScope()
    val appear = remember { Animatable(0f) }
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    var marking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(MOTION_MILLIS, easing = EaseOutQuint)) }
    LaunchedEffect(leaving) {
        val then = leaving ?: return@LaunchedEffect
        appear.animateTo(0f, tween(MOTION_MILLIS, easing = EaseOutQuint))
        then()
    }
    fun close(then: () -> Unit = {}) {
        if (leaving == null) leaving = { onDismiss(); then() }
    }

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        TraceOverlay("ChatPreview")
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        SideEffect { window?.let { fillScreen(it, light) } }
        val cs = MaterialTheme.colorScheme
        val view = LocalView.current
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = appear.value }
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(remember { MutableInteractionSource() }, indication = null) { close() },
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), contentAlignment = Alignment.Center) {
                val width = min(maxWidth, MaxCardWidth)
                val height = min(maxHeight - 72.dp, MaxCardHeight)
                Column(
                    Modifier.graphicsLayer {
                        val scale = 0.9f + 0.1f * appear.value
                        scaleX = scale
                        scaleY = scale
                    },
                ) {
                    Box(
                        Modifier
                            .size(width, height)
                            .shadow(32.dp, RoundedCornerShape(20.dp), ambientColor = Color.Black.copy(alpha = 0.28f), spotColor = Color.Black.copy(alpha = 0.28f))
                            .clip(RoundedCornerShape(20.dp))
                            .background(cs.surface)
                            .consumeWindowInsets(WindowInsets.systemBars.union(WindowInsets.ime)),
                    ) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides rememberScreenViewModelStoreOwner()) {
                            ChatScreen(chatId = chat.id, onBack = { close() }, preview = true)
                        }
                        Box(
                            Modifier
                                .matchParentSize()
                                .clickable(remember { MutableInteractionSource() }, indication = null) { close(onOpen) },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.width(width), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (readAction != null) {
                            PreviewAction(
                                icon = readAction.icon,
                                label = stringResource(readAction.label),
                                background = cs.surfaceContainerHigh,
                                foreground = cs.onSurface,
                                busy = marking,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (marking || leaving != null) return@PreviewAction
                                marking = true
                                scope.launch {
                                    actions.mark(targets, readAction).join()
                                    Haptics.tap(view)
                                    close()
                                }
                            }
                        }
                        PreviewAction(
                            icon = Symbols.chat,
                            label = stringResource(R.string.chat_preview_open),
                            background = cs.primary,
                            foreground = cs.onPrimary,
                            modifier = Modifier.weight(1f),
                        ) { close(onOpen) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewAction(
    icon: Int,
    label: String,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    height: Dp = 52.dp,
    onTap: () -> Unit,
) {
    Row(
        modifier
            .height(height)
            .clip(RoundedCornerShape(26.dp))
            .background(background)
            .clickable(enabled = !busy, onClick = onTap),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), color = foreground, strokeWidth = 2.dp)
        } else {
            SymbolIcon(icon, color = foreground, size = 20.dp)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            color = foreground,
            fontSize = 15.sp,
            fontWeight = FontWeight.W600,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
