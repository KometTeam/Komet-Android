package pw.komet.app.backend.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveProtocolModelsTest {

    @Test
    fun `chat list fixture decodes marker`() {
        val response = decodeFixture(
            "/protocol/chats/chats_list_response.json",
            ChatsListResponse.serializer(),
        )

        assertEquals(77L, response.chats.single().resolvedId)
        assertEquals(900L, response.marker)
    }

    @Test
    fun `folders fixture preserves mixed order identifiers`() {
        val response = decodeFixture(
            "/protocol/chats/folders_response.json",
            FoldersResponse.serializer(),
        )

        assertEquals(listOf("private", "7", "work"), response.resolvedOrder())
    }

    @Test
    fun `search fixture preserves result objects`() {
        val response = decodeFixture(
            "/protocol/search/search_response.json",
            SearchResponse.serializer(),
        )

        assertEquals("fixture", response.result.single().message?.text)
    }

    @Test
    fun `video fixture maps uppercase server keys in quality order`() {
        val response = decodeFixture(
            "/protocol/media/video_play_response.json",
            VideoPlayResponse.serializer(),
        )

        assertEquals("1080p", response.mp4Sources().first().first)
        assertEquals("https://example.invalid/video-1080.mp4", response.mp4Sources().first().second)
        assertEquals("https://example.invalid/master.m3u8", response.hls)
    }

    private fun <T> decodeFixture(path: String, serializer: KSerializer<T>): T {
        val fixture = checkNotNull(javaClass.getResource(path)) { "Missing fixture $path" }.readText()
        return ProtocolJson.decodeFromString(serializer, fixture)
    }

    /** The shape the Dart client sends; a made-up field name closes the connection. */

    @Test
    fun aSearchAnswerKeepsTheMessageAndTheMatchedTerms() {
        val response = ProtocolJson.decodeFromString(
            ChatMessageSearchResponse.serializer(),
            """{"result":[{"message":{"id":"5","sender":9,"time":12,"text":"hi"},"highlights":["hi"]}]}""",
        )

        val hit = response.result.single()
        assertEquals("5", hit.message?.resolvedId)
        assertEquals(listOf("hi"), hit.highlights)
    }

    /** A forward names its source and carries both flags; a dropped `false` changes it. */
}
