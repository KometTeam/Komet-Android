package pw.komet.app.frontend.chats.chat

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ContactPayload

class PeerCardTest {
    @Test
    fun groupsCanBeTheOnlyFactOnTheCard() {
        assertEquals(PeerCard(null, null, 2), PeerCard.of(ContactPayload(), 2))
    }

    @Test
    fun onlyACompleteHistoryStartingWithThePeersFirstOrdinaryMessageQualifies() {
        val theirs = ChatMessage("1", 7, "hello", 1, null, null, null, null, null)
        val mine = theirs.copy(id = "2", senderId = 8)
        val service = mine.copy(control = ControlMessage(ControlKind.Created, 8, emptyList(), null))
        assertTrue(peerWroteFirst(7, listOf(service, theirs, mine), hasMoreHistory = false))
        assertFalse(peerWroteFirst(7, listOf(theirs, mine), hasMoreHistory = true))
        assertFalse(peerWroteFirst(7, listOf(mine, theirs), hasMoreHistory = false))
        assertFalse(peerWroteFirst(7, listOf(service), hasMoreHistory = false))
        assertFalse(peerWroteFirst(7, emptyList(), hasMoreHistory = false))
    }

    @Test
    fun aStrangersCountryAndJoiningTimeAreRead() {
        val card = PeerCard.of(ContactPayload(country = "ru", registrationTime = JsonPrimitive(1_700_000_000_000L)))
        assertEquals(PeerCard("RU", 1_700_000_000_000L), card)
    }

    @Test
    fun aJoiningTimeInSecondsIsTakenAsSeconds() {
        assertEquals(1_700_000_000_000L, PeerCard.of(ContactPayload(registrationTime = JsonPrimitive(1_700_000_000L)))?.registeredAt)
    }

    @Test
    fun aCardWithNothingToSayIsNoCard() {
        assertNull(PeerCard.of(ContactPayload(country = "1", registrationTime = JsonPrimitive(0))))
    }

    @Test
    fun theFlagIsMadeOfRegionalIndicators() {
        assertEquals("\uD83C\uDDF7\uD83C\uDDFA", PeerCard.flagOf("RU"))
    }
}
