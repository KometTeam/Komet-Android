package pw.komet.app.frontend.chats.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

/**
 * Where the long-press menu goes, Telegram's way (deviation: the original opens it at the finger):
 * the reactions just above the bubble, the actions just under it, both on the bubble's side. When
 * the three do not fit where the message stands, the message is moved ([shift]) until they do; a
 * message too tall for that keeps its place, and the reactions and actions open together at the
 * finger ([stacked]). All lengths in pixels.
 */
data class MessageMenuPlacement(
    val shift: Float,
    val pillLeft: Float,
    val pillTop: Float,
    val menuLeft: Float,
    val menuTop: Float,
    val stacked: Boolean,
) {
    companion object {
        fun of(
            bubble: Rect,
            area: Rect,
            tapPoint: Offset,
            pillWidth: Float,
            pillHeight: Float,
            menuWidth: Float,
            menuHeight: Float,
            gap: Float,
        ): MessageMenuPlacement {
            val pillBlock = if (pillHeight > 0f) pillHeight + gap else 0f
            val menuBlock = if (menuHeight > 0f) menuHeight + gap else 0f
            val needed = pillBlock + bubble.height + menuBlock
            val rightSide = bubble.center.x > area.center.x
            fun leftFor(width: Float): Float {
                val wanted = if (rightSide) bubble.right - width else bubble.left
                return wanted.coerceIn(area.left, (area.right - width).coerceAtLeast(area.left))
            }
            if (needed <= area.height) {
                var shift = 0f
                val top = bubble.top - pillBlock
                if (top < area.top) shift = area.top - top
                val bottom = bubble.bottom + menuBlock + shift
                if (bottom > area.bottom) shift -= bottom - area.bottom
                return MessageMenuPlacement(
                    shift = shift,
                    pillLeft = leftFor(pillWidth),
                    pillTop = bubble.top + shift - pillBlock,
                    menuLeft = leftFor(menuWidth),
                    menuTop = bubble.bottom + shift + gap,
                    stacked = false,
                )
            }
            val stack = pillBlock + menuHeight
            val below = area.bottom - tapPoint.y >= stack || tapPoint.y - area.top < stack
            val top = (if (below) tapPoint.y else tapPoint.y - stack)
                .coerceIn(area.top, (area.bottom - stack).coerceAtLeast(area.top))
            val width = maxOf(pillWidth, menuWidth)
            val left = tapPoint.x.coerceIn(area.left, (area.right - width).coerceAtLeast(area.left))
            return MessageMenuPlacement(
                shift = 0f,
                pillLeft = left,
                pillTop = top,
                menuLeft = left,
                menuTop = top + pillBlock,
                stacked = true,
            )
        }
    }
}
