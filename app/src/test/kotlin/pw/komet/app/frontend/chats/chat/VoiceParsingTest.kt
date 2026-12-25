package pw.komet.app.frontend.chats.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import java.util.Base64

/** An AUDIO attach, and the three shapes its `wave` has been seen to arrive in. */
class VoiceParsingTest {
    private fun voiceMessage(wave: kotlinx.serialization.json.JsonElement?) = ContentMessagePayload(
        id = JsonPrimitive("900"),
        sender = JsonPrimitive(7),
        time = JsonPrimitive(1_000L),
        attaches = listOf(
            ContentAttachmentPayload(
                type = "AUDIO",
                audioId = JsonPrimitive(3204392747036L),
                url = "https://a.example/audio?cid=x",
                duration = JsonPrimitive(2000),
                wave = wave,
            ),
        ),
    )

    @Test
    fun `an audio attach becomes a voice with its id, address and duration in ms`() {
        val message = checkNotNull(parseChatMessage(voiceMessage(wave = null)))

        val voice = checkNotNull(message.voice)
        assertEquals(3204392747036L, voice.audioId)
        assertEquals("https://a.example/audio?cid=x", voice.url)
        assertEquals(2000L, voice.durationMs)
        assertTrue("no amplitudes came, so none are invented", voice.wave.isEmpty())
        assertNull("a playable voice is not also described in words", message.attachPreview)
    }

    @Test
    fun `a wave sent as a byte array is read as unsigned amplitudes`() {
        val wave = JsonArray(listOf(0, 12, 200, 255).map(::JsonPrimitive))

        val voice = checkNotNull(parseChatMessage(voiceMessage(wave))?.voice)

        assertEquals(listOf(0, 12, 200, 255), voice.wave)
    }

    @Test
    fun `a wave sent as a string is read as the codes of its characters`() {
        val wave = JsonPrimitive(String(charArrayOf(3.toChar(), 40.toChar(), 250.toChar())))

        val voice = checkNotNull(parseChatMessage(voiceMessage(wave))?.voice)

        assertEquals(listOf(3, 40, 250), voice.wave)
    }

    @Test
    fun `a wave sent as a binary blob is decoded`() {
        val bytes = byteArrayOf(1, 100, -1, -128)
        val wave = JsonObject(mapOf("\$bin" to JsonPrimitive(Base64.getEncoder().encodeToString(bytes))))

        val voice = checkNotNull(parseChatMessage(voiceMessage(wave))?.voice)

        assertEquals(listOf(1, 100, 255, 128), voice.wave)
    }

    @Test
    fun `a broken blob is no wave rather than a crash`() {
        val wave = JsonObject(mapOf("\$bin" to JsonPrimitive("%%% not base64 %%%")))

        val voice = checkNotNull(parseChatMessage(voiceMessage(wave))?.voice)

        assertTrue(voice.wave.isEmpty())
    }
}
