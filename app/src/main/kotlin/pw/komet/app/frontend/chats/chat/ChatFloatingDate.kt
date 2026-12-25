package pw.komet.app.frontend.chats.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay

/**
 * Telegram's floating date (`ChatActivity.floatingDateView`): the day of the topmost message,
 * on the same pill as the list's own separators, at the top of the chat — lifted by a light
 * shadow, since unlike them it lies over bubbles of the same colour. A deviation from the
 * original, which has none.
 *
 * The list is reversed, so an item's offset counts from the bottom and its top, measured from
 * the list's top edge, is `viewportEndOffset − (offset + size)`. The separator that matters is
 * the topmost one still partly in view: once its top has gone under the edge it is hidden and
 * the floating pill stands in for it; while its bottom is between one and two pill heights
 * below the edge it pushes the floating pill up and out, so the two never overlap.
 *
 * Everything per frame is read in graphics layers; only a change of day, or of whether a
 * separator is pinned, recomposes.
 */
@Stable
internal class FloatingDateState(
    private val listState: LazyListState,
    private val items: () -> List<ChatListItem>,
) {
    private data class Separator(val key: Any, val bottom: Int, val height: Int)

    /** The topmost separator with any part still in view. */
    private val anchorSeparator: Separator? by derivedStateOf {
        val layout = listState.layoutInfo
        val rows = items()
        var anchor: Separator? = null
        for (info in layout.visibleItemsInfo) {
            val bottom = layout.viewportEndOffset - info.offset
            if (bottom > 0 && (anchor == null || bottom < anchor.bottom) &&
                rows.getOrNull(rows.lastIndex - info.index) is DateItem
            ) {
                anchor = Separator(info.key, bottom, info.size)
            }
        }
        anchor
    }

    val day: Long? by derivedStateOf {
        val rows = items()
        var highestIndex = -1
        var dayStartMs: Long? = null
        for (info in listState.layoutInfo.visibleItemsInfo) {
            if (info.index > highestIndex) {
                dayStartMs = when (val item = rows.getOrNull(rows.lastIndex - info.index)) {
                    is MessageItem -> item.dayStartMs
                    is DateItem -> item.dayStartMs
                    else -> continue
                }
                highestIndex = info.index
            }
        }
        dayStartMs
    }

    val pinned: Boolean by derivedStateOf { anchorSeparator?.let { it.bottom <= it.height } == true }

    /** Read in a graphics layer: whether the separator under [key] is the one the pill replaces. */
    fun hides(key: Any): Boolean {
        val anchor = anchorSeparator ?: return false
        return anchor.key == key && anchor.bottom <= anchor.height
    }

    /** Read in a graphics layer: how far an incoming separator has pushed the pill up. */
    fun push(): Float {
        val anchor = anchorSeparator ?: return 0f
        val bottom = anchor.bottom
        val height = anchor.height
        return if (bottom > height && bottom < height * 2) (bottom - height * 2).toFloat() else 0f
    }

}

/**
 * Shown while the list moves — 150 ms in — and for 500 ms after it stops, then 150 ms out;
 * held while a separator is pinned under it.
 */
@Composable
internal fun FloatingDate(state: FloatingDateState, listState: LazyListState, modifier: Modifier = Modifier) {
    val day = state.day ?: return
    val scrolling by rememberUpdatedState(listState.isScrollInProgress)
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling) {
        if (scrolling) {
            shown = true
        } else {
            delay(HIDE_DELAY_MILLIS)
            shown = false
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (shown || state.pinned) 1f else 0f,
        animationSpec = tween(FADE_MILLIS),
        label = "floatingDate",
    )
    val visible by remember { derivedStateOf { alpha > 0f } }
    if (!visible) return
    DateSeparator(
        dayStartMs = day,
        lifted = true,
        modifier = modifier.graphicsLayer {
            this.alpha = alpha
            translationY = state.push()
        },
    )
}

private const val FADE_MILLIS = 150
private const val HIDE_DELAY_MILLIS = 500L
