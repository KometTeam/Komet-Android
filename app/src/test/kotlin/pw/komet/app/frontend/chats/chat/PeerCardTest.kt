package pw.komet.app.frontend.chats.chat

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pw.komet.app.backend.protocol.ContactPayload

class PeerCardTest {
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
