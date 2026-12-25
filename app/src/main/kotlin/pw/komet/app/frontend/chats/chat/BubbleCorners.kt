package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import pw.komet.app.core.config.BubbleBehavior

/** Where a bubble sits in a run of messages from one sender. */
enum class BubbleShape { Single, Top, Bottom, Middle }

/** A bubble's four corners in dp, clockwise from the top left. */
data class BubbleCorners(val topLeft: Float, val topRight: Float, val bottomRight: Float, val bottomLeft: Float) {
    fun toShape(): RoundedCornerShape = RoundedCornerShape(topLeft.dp, topRight.dp, bottomRight.dp, bottomLeft.dp)

    companion object {
        const val SMALL = 4f

        /**
         * The original's `computeBubbleRadius`, with its two shapes — 20 dp and 4 dp corners —
         * opened up into any [radius] (deviation, the owner's): every corner [radius] and,
         * unless the behaviour is immutable or the bubble stands alone, the corners on the
         * sender's side cut to [SMALL] where it meets its neighbours — never rounder than the rest.
         */
        fun of(shape: BubbleShape, isMe: Boolean, radius: Float, behavior: BubbleBehavior): BubbleCorners {
            val base = radius
            val cut = minOf(SMALL, radius)
            if (behavior == BubbleBehavior.Immutable || shape == BubbleShape.Single) return BubbleCorners(base, base, base, base)
            val cutTop = shape == BubbleShape.Bottom || shape == BubbleShape.Middle
            val cutBottom = shape == BubbleShape.Top || shape == BubbleShape.Middle
            return if (isMe) {
                BubbleCorners(base, if (cutTop) cut else base, if (cutBottom) cut else base, base)
            } else {
                BubbleCorners(if (cutTop) cut else base, base, base, if (cutBottom) cut else base)
            }
        }
    }
}
