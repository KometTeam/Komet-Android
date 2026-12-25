package pw.komet.app.data.chats

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import pw.komet.app.backend.protocol.ProtocolJson

class MessageCopyTest {
    private fun copy(json: String) = MessageCopy.of(ProtocolJson.parseToJsonElement(json) as JsonObject)

    @Test
    fun textAndFormattingTravelAsTheyWere() {
        val wire = copy("""{"text":"hi","elements":[{"type":"STRONG","from":0,"length":2}]}""")!!.wire(-1)
        assertEquals("hi", wire["text"]!!.jsonPrimitive.content)
        assertEquals(1, wire["elements"]!!.jsonArray.size)
        assertEquals(-1L, wire["cid"]!!.jsonPrimitive.content.toLong())
    }

    @Test
    fun aPhotoIsSentByItsTokenNotItsAddress() {
        val wire = copy("""{"text":"","attaches":[{"_type":"PHOTO","photoToken":"tok","baseUrl":"https://x"}]}""")!!.wire(-1)
        val attach = wire["attaches"]!!.jsonArray.single().jsonObject
        assertEquals("tok", attach["photoToken"]!!.jsonPrimitive.content)
        assertFalse("baseUrl" in attach)
        assertFalse("text" in wire)
    }

    @Test
    fun aForwardWithATextOfItsOwnCannotBeCopied() {
        assertNull(copy("""{"text":"my comment","link":{"type":"FORWARD","message":{"text":"orig"}}}"""))
    }

    @Test
    fun aForwardIsCopiedFromItsOriginal() {
        val wire = copy("""{"text":"","link":{"type":"FORWARD","message":{"text":"orig"}}}""")!!.wire(-1)
        assertEquals("orig", wire["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun keyboardsAndPreviewsAreDroppedButAPollMakesItImpossible() {
        val kept = copy("""{"text":"a","attaches":[{"_type":"INLINE_KEYBOARD"},{"_type":"SHARE","url":"u"}]}""")!!.wire(-1)
        assertEquals(0, kept["attaches"]!!.jsonArray.size)
        assertNull(copy("""{"text":"q","attaches":[{"_type":"POLL","pollId":1}]}"""))
        assertNull(copy("""{"text":"","attaches":[{"_type":"CONTROL","event":"new"}]}"""))
        assertNull(copy("""{"text":"  "}"""))
    }

    @Test
    fun aVoiceWithoutAWaveGetsEightyZeros() {
        val attach = copy("""{"attaches":[{"_type":"AUDIO","token":"t","duration":1200}]}""")!!.wire(-1)["attaches"]!!.jsonArray.single().jsonObject
        val bin = attach["wave"]!!.jsonObject["\$bin"]!!.jsonPrimitive.content
        assertEquals(80, java.util.Base64.getDecoder().decode(bin).size)
        assertEquals(1200L, attach["duration"]!!.jsonPrimitive.content.toLong())
    }
}
