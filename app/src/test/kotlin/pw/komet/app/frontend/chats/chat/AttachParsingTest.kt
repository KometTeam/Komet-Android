package pw.komet.app.frontend.chats.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ProtocolJson

class AttachParsingTest {
    private fun parse(attach: String): ChatMessage = parseChatMessage(
        ProtocolJson.decodeFromString<ContentMessagePayload>(
            """{"id":"1","sender":5,"time":10,"text":"","attaches":[$attach]}""",
        ),
    )!!

    @Test
    fun aStickerIsDrawnFromItsUrlAndCarriesNoLabel() {
        val message = parse("""{"_type":"STICKER","url":"https://i.oneme.ru/s.png","width":170,"height":170}""")

        assertEquals(StickerAttach("https://i.oneme.ru/s.png", null, null), message.sticker)
        assertNull(message.attachPreview)
    }

    @Test
    fun aPollIsFoundUnderEitherIdName() {
        assertEquals(PollAttach(42, "Q"), parse("""{"_type":"POLL","pollId":42,"title":"Q"}""").poll)
        assertEquals(PollAttach(7, "Ask"), parse("""{"_type":"POLL","id":"7","question":"Ask"}""").poll)
    }

    @Test
    fun aContactCardNamesThePersonAndTakesTheIdFromUserId() {
        val contact = parse(
            """{"_type":"CONTACT","userId":" 99 ","firstName":"Anna","lastName":"Ivanova","phoneNumber":79001234567}""",
        ).contact!!

        assertEquals(99L, contact.contactId)
        assertEquals("Anna Ivanova", contact.displayName)
        assertEquals("Anna", contact.nameForAdd)
        assertEquals("79001234567", contact.phone)
    }

    @Test
    fun aContactWithoutNamesFallsBackToItsName() {
        val contact = parse("""{"_type":"CONTACT","contactId":3,"name":"Bob"}""").contact!!

        assertEquals("Bob", contact.displayName)
    }

    @Test
    fun aLocationReadsItsCoordinates() {
        val location = parse(
            """{"_type":"LOCATION","latitude":55.75,"longitude":"37.61","zoom":12,"title":"Moscow"}""",
        ).location!!

        assertEquals(LocationAttach(55.75, 37.61, 12.0, "Moscow", null), location)
    }
}
