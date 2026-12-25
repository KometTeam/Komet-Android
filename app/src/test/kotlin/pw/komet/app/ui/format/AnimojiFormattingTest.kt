package pw.komet.app.ui.format

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pw.komet.app.backend.protocol.MessageElementPayload
import pw.komet.app.frontend.chats.chat.formatElements
import pw.komet.app.frontend.chats.chat.parseFormats

class AnimojiFormattingTest {
    private fun animoji(start: Int, length: Int, url: String = "u$start") =
        FormatRange(TextFormat.Animoji, start, length, entityId = 7, url = url)

    @Test
    fun aMessageOfAnimojiAloneIsDrawnLarge() {
        assertEquals(listOf("u0"), MessageFormatting.animojiOnly("😀", listOf(animoji(0, 2))))
        assertEquals(listOf("u0", "u3"), MessageFormatting.animojiOnly("😀 😂 ", listOf(animoji(0, 2), animoji(3, 2))))
    }

    @Test
    fun textBesideAnimojiOrTooManyOfThemIsAnOrdinaryMessage() {
        assertNull(MessageFormatting.animojiOnly("hi 😀", listOf(animoji(3, 2))))
        assertNull(MessageFormatting.animojiOnly("😀", emptyList()))
        val five = (0 until 5).map { animoji(it * 2, 2) }
        assertNull(MessageFormatting.animojiOnly("😀😀😀😀😀", five))
    }

    @Test
    fun anAnimojiRunCarriesItsAnimationToThePiece() {
        val pieces = MessageFormatting.pieces("a😀b", listOf(animoji(1, 2, "lottie")))
        assertEquals(listOf(null, "lottie", null), pieces.map { it.animojiUrl })
        assertEquals("😀", pieces[1].text)
    }

    @Test
    fun theComposerKeepsAnAnimojiUntilItIsEditedAway() {
        val formatting = ComposerFormatting()
        formatting.addAnimoji(0, 2, 7, "lottie")
        formatting.remap("😀", "😀 hi")
        assertEquals(listOf(FormatRange(TextFormat.Animoji, 0, 2, entityId = 7, url = "lottie")), formatting.ranges())
        formatting.remap("😀 hi", "x hi")
        assertEquals(emptyList<FormatRange>(), formatting.ranges())
    }

    @Test
    fun anAnimojiGoesOutWithItsAnimationAndComesBackWithIt() {
        val wire = formatElements(listOf(animoji(0, 2, "lottie"))).single()
        assertEquals("ANIMOJI", wire.type)
        assertEquals(JsonObject(mapOf("animojiLottieUrl" to JsonPrimitive("lottie"))), wire.attributes)
        val back = parseFormats(listOf(wire)).single()
        assertEquals("lottie", back.url)
        assertEquals(7L, back.entityId)
        val link = MessageElementPayload(
            type = "LINK",
            from = JsonPrimitive(0),
            length = JsonPrimitive(3),
            attributes = JsonObject(mapOf("url" to JsonPrimitive("https://a"))),
        )
        assertEquals("https://a", parseFormats(listOf(link)).single().url)
    }

    @Test
    fun rangesThatOverlapAreNotAJumboMessageAndDoNotThrow() {
        assertNull(MessageFormatting.animojiOnly("😀😀", listOf(animoji(0, 2), animoji(0, 2))))
        assertNull(MessageFormatting.animojiOnly("😀😀😀😀😀", listOf(animoji(0, 10), animoji(5, 2))))
        assertNull(MessageFormatting.animojiOnly("😀", listOf(animoji(0, 50), animoji(1, 50))))
    }
}
