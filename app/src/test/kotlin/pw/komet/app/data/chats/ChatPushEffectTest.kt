package pw.komet.app.data.chats

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatPushEffectTest {
    private fun effect(
        storedCreated: Long? = 100,
        created: Long? = 100,
        status: String? = "ACTIVE",
        hasLastMessage: Boolean = true,
        newMessages: Long = 0,
        lastEventTime: Long? = 500,
    ) = ChatPushEffect.of(storedCreated, created, status, hasLastMessage, newMessages, lastEventTime)

    @Test
    fun anOrdinaryChangeIsStored() {
        assertEquals(ChatPushEffect.Store, effect())
        assertEquals(ChatPushEffect.Store, effect(hasLastMessage = false))
        assertEquals(ChatPushEffect.Store, effect(storedCreated = null, created = 300, hasLastMessage = false))
    }

    @Test
    fun aPushAboutAnOlderLifeOfTheChatIsStale() {
        assertEquals(ChatPushEffect.Ignore, effect(created = 50))
        assertEquals(ChatPushEffect.Store, effect(created = 0))
    }

    @Test
    fun removedTakesTheChatAway() {
        assertEquals(ChatPushEffect.Remove, effect(status = "REMOVED"))
    }

    @Test
    fun aCreatedMovedOnWithNothingInItIsAClearedHistory() {
        assertEquals(ChatPushEffect.ClearHistory(500), effect(created = 300, hasLastMessage = false))
        assertEquals(ChatPushEffect.Store, effect(created = 300, hasLastMessage = true))
        assertEquals(ChatPushEffect.Store, effect(created = 300, hasLastMessage = false, newMessages = 2))
        assertEquals(ChatPushEffect.Store, effect(created = 300, hasLastMessage = false, status = "LEFT"))
        assertEquals(ChatPushEffect.Store, effect(created = 300, hasLastMessage = false, lastEventTime = null))
    }
}
