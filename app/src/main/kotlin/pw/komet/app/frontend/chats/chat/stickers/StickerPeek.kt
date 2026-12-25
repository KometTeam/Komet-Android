package pw.komet.app.frontend.chats.chat.stickers

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.data.stickers.Sticker
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.SymbolIcon

/** Where a sticker cell is on screen, so that the finger can be matched against it. */
data class PeekCell(val sticker: Sticker, val bounds: Rect)

/** One action under a lifted sticker. */
data class PeekAction(val icon: Int, val label: String, val onClick: () -> Unit)

/**
 * The sticker held up for a closer look, the original's `StickerPeekScope`: the cells report
 * where they are, the gesture lifts and slides, and [StickerPeekOverlay] draws it.
 */
@Stable
class StickerPeekState {
    val cells = mutableMapOf<String, PeekCell>()

    /** The cells' area on screen; the gesture's positions are relative to it. */
    var origin = Offset.Zero

    var lifted by mutableStateOf<Sticker?>(null)
        private set

    var menuOpen by mutableStateOf(false)
        private set

    var closing by mutableStateOf(false)
        private set

    fun lift(point: Offset): Boolean {
        val cell = cellAt(point) ?: return false
        closing = false
        menuOpen = false
        lifted = cell.sticker
        return true
    }

    fun slideTo(point: Offset) {
        if (menuOpen || closing) return
        val cell = cellAt(point) ?: return
        if (cell.sticker.id != lifted?.id) lifted = cell.sticker
    }

    fun release() {
        menuOpen = true
    }

    fun close() {
        menuOpen = false
        closing = true
    }

    internal fun closed() {
        closing = false
        lifted = null
    }

    private fun cellAt(point: Offset) = cells.values.firstOrNull { it.bounds.contains(point) }
}

/**
 * The lifted sticker over a dimmed screen (deviation: the original also blurs it): its emoji
 * above, the picture as large as two thirds of the screen's shorter side allows, the actions
 * below once the finger is up. It scales in from 80 % over 170 ms; a tap outside closes it.
 */
@Composable
fun StickerPeekOverlay(peek: StickerPeekState, actionsFor: (Sticker) -> List<PeekAction>) {
    val sticker = peek.lifted
    val view = LocalView.current
    val appear = remember { Animatable(0f) }
    var shownId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(sticker?.id) {
        val id = sticker?.id ?: return@LaunchedEffect
        if (shownId == null) Haptics.medium(view) else Haptics.selection(view)
        shownId = id
    }
    LaunchedEffect(sticker != null, peek.closing) {
        if (sticker == null) return@LaunchedEffect
        if (peek.closing) {
            appear.animateTo(0f, tween(APPEAR_MILLIS))
            shownId = null
            peek.closed()
        } else {
            appear.animateTo(1f, tween(APPEAR_MILLIS))
        }
    }
    BackHandler(enabled = peek.menuOpen) { peek.close() }
    sticker ?: return
    val menuAlpha by animateFloatAsState(
        targetValue = if (peek.menuOpen) 1f else 0f,
        animationSpec = tween(MENU_FADE_MILLIS, easing = EaseOutCubic),
        label = "peekMenu",
    )
    val actions = actionsFor(sticker)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = EaseOut.transform(appear.value) }
            .background(Color.Black.copy(alpha = 0.3f))
            .then(
                if (peek.menuOpen) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = peek::close,
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val menuHeight = if (actions.isEmpty()) 0.dp else MENU_GAP + MENU_ITEM_HEIGHT * actions.size + MENU_PADDING * 2
        val room = maxHeight - SCREEN_MARGIN - TAGS_SLOT - menuHeight
        val previewSize = maxOf(MIN_PREVIEW, minOf(minOf(maxWidth, maxHeight) * 0.66f, room))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer {
                val t = EaseOut.transform(appear.value)
                scaleX = 0.8f + 0.2f * t
                scaleY = 0.8f + 0.2f * t
            },
        ) {
            if (sticker.tags.isNotEmpty()) {
                Text(sticker.tags.take(MAX_TAGS).joinToString(" "), fontSize = 24.sp, maxLines = 1)
                Spacer(Modifier.height(18.dp))
            }
            StickerImage(sticker.url, sticker.lottieUrl, Modifier.size(previewSize))
            if (actions.isNotEmpty()) {
                Spacer(Modifier.height(MENU_GAP))
                PeekMenu(actions, Modifier.graphicsLayer { alpha = menuAlpha }, enabled = peek.menuOpen) { action ->
                    Haptics.tap(view)
                    peek.close()
                    action.onClick()
                }
            }
        }
    }
}

@Composable
private fun PeekMenu(actions: List<PeekAction>, modifier: Modifier, enabled: Boolean, onAction: (PeekAction) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .width(MENU_WIDTH)
            .clip(RoundedCornerShape(20.dp))
            .background(cs.surfaceContainerHigh)
            .padding(vertical = MENU_PADDING),
    ) {
        actions.forEach { action ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(MENU_ITEM_HEIGHT)
                    .clickable(enabled = enabled) { onAction(action) }
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SymbolIcon(action.icon, color = cs.onSurface, size = 20.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    action.label,
                    color = cs.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.W500,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val APPEAR_MILLIS = 170
private const val MENU_FADE_MILLIS = 160
private const val MAX_TAGS = 6
private val MENU_WIDTH = 240.dp
private val MENU_ITEM_HEIGHT = 42.dp
private val MENU_PADDING = 6.dp
private val MENU_GAP = 16.dp
private val SCREEN_MARGIN = 32.dp
private val TAGS_SLOT = 60.dp
private val MIN_PREVIEW = 96.dp
