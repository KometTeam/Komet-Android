package pw.komet.app.backend.sdk

import kolibri.sdk.DraftStyle
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import pw.komet.app.backend.protocol.MessageElementPayload

class SdkDraftTest {
    private fun element(type: String, from: Int, length: Int, entityId: Long? = null) =
        MessageElementPayload(type = type, from = JsonPrimitive(from), length = JsonPrimitive(length), entityId = entityId?.let(::JsonPrimitive))

    @Test
    fun rangesAreRecountedInCodePoints() {
        val text = "🔥 hot Ivan"
        val elements = SdkDraft.elements(
            text,
            listOf(element("STRONG", 3, 3), element("USER_MENTION", 7, 4, entityId = 5), element("ANIMOJI", 0, 2, entityId = 9)),
        )

        assertEquals(listOf(2 to 3, 6 to 4, 0 to 1), elements.map { it.start to it.length })
        assertEquals(listOf(DraftStyle.BOLD, DraftStyle.MENTION, DraftStyle.ANIMOJI), elements.map { it.style })
        assertEquals(5L, elements[1].userId)
        assertEquals(9L, elements[2].assetId)
    }

    @Test
    fun whatTheSdkCannotCarryIsLeftOut() {
        val elements = SdkDraft.elements(
            "a link and @someone",
            listOf(element("LINK", 2, 4), element("USER_MENTION", 11, 8), element("STRIKETHROUGH", 15, 40), element("UNKNOWN", 0, 1)),
        )

        assertEquals(listOf(DraftStyle.STRIKETHROUGH), elements.map { it.style })
        assertEquals(15 to 4, elements.single().let { it.start to it.length })
    }

    @Test
    fun anAnimojiCarriesItsAnimation() {
        val animoji = element("ANIMOJI", 0, 2, entityId = 9).copy(
            attributes = JsonObject(mapOf("animojiLottieUrl" to JsonPrimitive("https://st.example/fire.json"))),
        )

        assertEquals("https://st.example/fire.json", SdkDraft.elements("🔥", listOf(animoji)).single().lottieUrl)
    }
}
