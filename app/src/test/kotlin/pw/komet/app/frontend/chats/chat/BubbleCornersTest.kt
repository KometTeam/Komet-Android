package pw.komet.app.frontend.chats.chat

import org.junit.Assert.assertEquals
import org.junit.Test
import pw.komet.app.core.config.BubbleBehavior

class BubbleCornersTest {
    private fun of(shape: BubbleShape, isMe: Boolean, radius: Float = 20f, behavior: BubbleBehavior = BubbleBehavior.Mutable) =
        BubbleCorners.of(shape, isMe, radius, behavior)

    @Test
    fun aRunCutsTheSendersSideWhereBubblesMeet() {
        assertEquals(BubbleCorners(20f, 20f, 4f, 20f), of(BubbleShape.Top, isMe = true))
        assertEquals(BubbleCorners(20f, 4f, 4f, 20f), of(BubbleShape.Middle, isMe = true))
        assertEquals(BubbleCorners(20f, 4f, 20f, 20f), of(BubbleShape.Bottom, isMe = true))
        assertEquals(BubbleCorners(20f, 20f, 20f, 4f), of(BubbleShape.Top, isMe = false))
        assertEquals(BubbleCorners(4f, 20f, 20f, 4f), of(BubbleShape.Middle, isMe = false))
        assertEquals(BubbleCorners(4f, 20f, 20f, 20f), of(BubbleShape.Bottom, isMe = false))
    }

    @Test
    fun aLoneBubbleOrAnImmutableOneIsEvenAllRound() {
        assertEquals(BubbleCorners(20f, 20f, 20f, 20f), of(BubbleShape.Single, isMe = true))
        assertEquals(BubbleCorners(20f, 20f, 20f, 20f), of(BubbleShape.Middle, isMe = false, behavior = BubbleBehavior.Immutable))
    }

    @Test
    fun theDesktopStyleIsNearlySquare() {
        assertEquals(BubbleCorners(4f, 4f, 4f, 4f), of(BubbleShape.Middle, isMe = true, radius = 4f))
        assertEquals(BubbleCorners(4f, 4f, 4f, 4f), of(BubbleShape.Single, isMe = false, radius = 4f))
    }

    @Test
    fun anyRadiusIsTakenAndACutNeverRoundsMoreThanTheRest() {
        assertEquals(BubbleCorners(12f, 4f, 4f, 12f), of(BubbleShape.Middle, isMe = true, radius = 12f))
        assertEquals(BubbleCorners(2f, 2f, 2f, 2f), of(BubbleShape.Top, isMe = true, radius = 2f))
        assertEquals(BubbleCorners(0f, 0f, 0f, 0f), of(BubbleShape.Bottom, isMe = false, radius = 0f))
    }
}
