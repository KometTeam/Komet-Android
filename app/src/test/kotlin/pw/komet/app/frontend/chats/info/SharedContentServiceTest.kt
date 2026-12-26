package pw.komet.app.frontend.chats.info

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ContentMessagesResponse
import pw.komet.app.frontend.chats.chat.MediaKind

class SharedContentServiceTest {
    @Test
    fun mediaPageFiltersSortsAndDeduplicatesAttachments() {
        val photo = ContentAttachmentPayload(
            type = "PHOTO",
            photoId = JsonPrimitive(11L),
            baseUrl = "https://example.invalid/photo.jpg",
            width = JsonPrimitive(640),
            height = JsonPrimitive(480),
        )
        val video = ContentAttachmentPayload(
            type = "VIDEO",
            videoId = JsonPrimitive(22L),
            token = "synthetic-token",
            thumbnail = "https://example.invalid/video.jpg",
        )
        val payload = ContentMessagesResponse(
            total = 8,
            messages = listOf(
                ContentMessagePayload(
                    id = JsonPrimitive(100L),
                    sender = JsonPrimitive(7L),
                    time = JsonPrimitive(1_000L),
                    attaches = listOf(photo, photo),
                ),
                ContentMessagePayload(
                    id = JsonPrimitive(200L),
                    sender = JsonPrimitive(8L),
                    time = JsonPrimitive(2_000L),
                    attaches = listOf(video),
                ),
            )
        )

        val page = parseSharedContentPage(payload, SharedContentKind.MEDIA)

        assertEquals(8, page.total)
        assertEquals(2, page.items.size)
        assertEquals("200", page.items.first().messageId)
        assertEquals(MediaKind.VIDEO, page.items.first().media?.kind)
        assertNotNull(page.items.last().media?.url)
    }

    @Test
    fun fileAndVoiceMetadataAreNormalized() {
        val filePayload = ContentMessagesResponse(
            messages = listOf(
                ContentMessagePayload(
                    id = JsonPrimitive("301"),
                    time = JsonPrimitive(3_000L),
                    attaches = listOf(
                        ContentAttachmentPayload(
                            type = "FILE",
                            fileId = JsonPrimitive(42L),
                            name = "synthetic.pdf",
                            size = JsonPrimitive(4096L),
                        ),
                    ),
                ),
            ),
        )
        val voicePayload = ContentMessagesResponse(
            messages = listOf(
                ContentMessagePayload(
                    id = JsonPrimitive("302"),
                    time = JsonPrimitive(3_001L),
                    attaches = listOf(
                        ContentAttachmentPayload(
                            type = "AUDIO",
                            audioId = JsonPrimitive(43L),
                            duration = JsonPrimitive(37_120L),
                            fileUrl = "https://example.invalid/voice.ogg",
                        ),
                    ),
                ),
            ),
        )

        val file = parseSharedContentPage(filePayload, SharedContentKind.FILES).items.single()
        val voice = parseSharedContentPage(voicePayload, SharedContentKind.VOICE).items.single()

        assertEquals("synthetic.pdf", file.title)
        assertEquals(42L, file.fileId)
        assertEquals(4096L, file.size)
        assertEquals(37_120L, voice.durationMs)
        assertEquals("https://example.invalid/voice.ogg", voice.url)
    }
}
