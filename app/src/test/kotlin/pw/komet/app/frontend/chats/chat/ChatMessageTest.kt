package pw.komet.app.frontend.chats.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.data.stories.StoryOwner
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentImagePayload
import pw.komet.app.backend.protocol.InlineButtonPayload
import pw.komet.app.backend.protocol.InlineKeyboardPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.MessageLinkPayload

class ChatMessageTest {
    @Test
    fun `wire story reply keeps its referenced owner and absolute expiry beside the message text`() {
        val payload = ProtocolJson.decodeFromString<ContentMessagePayload>(
            """{"id":"501","text":"Nice!","attaches":[{"_type":"STORY_REPLY","storyId":"99001",
                "owner":{"ownerId":-22,"type":2},"previewUrl":"https://example.test/preview",
                "expirationTime":"1796109226754"}]}""",
        )
        val message = checkNotNull(parseChatMessage(payload))
        val reply = checkNotNull(message.storyReply)
        assertEquals("Nice!", message.text)
        assertNull(message.attachPreview)
        assertEquals(StoryOwner(-22, 2), reply.owner)
        assertEquals(99001L, reply.storyId)
        assertEquals("https://example.test/preview", reply.previewUrl)
        assertTrue(reply.availableAt(1796109226754))
        assertFalse(reply.availableAt(1796109226755))
        assertFalse(reply.copy(expirationTime = 0L).availableAt(1796109226754))
    }

    @Test
    fun `forwarded story reply without preview remains a gone quote`() {
        val payload = ProtocolJson.decodeFromString<ContentMessagePayload>(
            """{"id":505,"link":{"type":"FORWARD","message":{"id":501,"text":"Nice!",
                "attaches":[{"_type":"STORY_REPLY","storyId":1,"owner":{"ownerId":"7"}}]}}}""",
        )
        val message = checkNotNull(parseChatMessage(payload))
        val quote = checkNotNull(message.storyReply)
        assertEquals("Nice!", message.text)
        assertEquals(StoryOwner(7), quote.owner)
        assertFalse(quote.availableAt(1))
        assertNull(message.attachPreview)
    }

    @Test
    fun `typed message parser resolves reply preview`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive("501"),
            sender = JsonPrimitive("202"),
            time = JsonPrimitive(1_000L),
            text = "Ответ",
            link = MessageLinkPayload(
                type = "REPLY",
                message = ContentMessagePayload(
                    id = JsonPrimitive(500),
                    sender = JsonPrimitive(101),
                    text = "Исходное сообщение",
                ),
            ),
        )

        val message = checkNotNull(parseChatMessage(payload))

        assertEquals("501", message.id)
        assertEquals(202L, message.senderId)
        assertEquals("500", message.reply?.messageId)
        assertEquals("Исходное сообщение", message.reply?.text)
    }

    @Test
    fun `a bot keyboard becomes rows of typed buttons`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive(900),
            sender = JsonPrimitive(303),
            text = "Выберите",
            attaches = listOf(
                ContentAttachmentPayload(
                    type = "INLINE_KEYBOARD",
                    callbackId = "cb-1",
                    keyboard = InlineKeyboardPayload(
                        buttons = listOf(
                            listOf(
                                InlineButtonPayload(type = "CALLBACK", text = "Да", payload = "yes"),
                                InlineButtonPayload(type = "CALLBACK", text = "Нет", payload = "no"),
                            ),
                            listOf(
                                InlineButtonPayload(
                                    type = "LINK",
                                    text = "Сайт",
                                    url = "https://komet.pw",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val keyboard = checkNotNull(parseChatMessage(payload)?.keyboard)

        assertEquals("cb-1", keyboard.callbackId)
        assertEquals(listOf(2, 1), keyboard.rows.map { it.size })
        assertEquals(InlineButtonKind.Callback, keyboard.rows[0][0].kind)
        assertEquals("yes", keyboard.rows[0][0].payload)
        assertEquals(InlineButtonKind.Link, keyboard.rows[1][0].kind)
        assertEquals("https://komet.pw", keyboard.rows[1][0].url)
    }

    /** The bots in a real history send this: the attach with nothing on it. */
    @Test
    fun `an empty keyboard attach leaves no keyboard`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive(901),
            sender = JsonPrimitive(303),
            text = "Просто текст",
            attaches = listOf(ContentAttachmentPayload(type = "INLINE_KEYBOARD")),
        )

        val message = checkNotNull(parseChatMessage(payload))

        assertNull(message.keyboard)
        assertNull(message.attachPreview)
    }

    @Test
    fun `an unknown button type is pressed as a callback`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive(902),
            sender = JsonPrimitive(303),
            attaches = listOf(
                ContentAttachmentPayload(
                    type = "INLINE_KEYBOARD",
                    keyboard = InlineKeyboardPayload(
                        buttons = listOf(listOf(InlineButtonPayload(type = "SOMETHING", text = "?"))),
                    ),
                ),
            ),
        )

        val keyboard = checkNotNull(parseChatMessage(payload)?.keyboard)

        assertEquals(InlineButtonKind.Callback, keyboard.rows[0][0].kind)
        assertNull(keyboard.callbackId)
    }

    @Test
    fun `buttons keep the servers type and place, a skipped one moving nothing`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive(903),
            sender = JsonPrimitive(303),
            attaches = listOf(
                ContentAttachmentPayload(
                    type = "INLINE_KEYBOARD",
                    keyboard = InlineKeyboardPayload(
                        buttons = listOf(
                            listOf(InlineButtonPayload(type = "chat", text = "Chat"), InlineButtonPayload(type = "MESSAGE", text = "Hi")),
                            listOf(
                                InlineButtonPayload(type = "CALLBACK", text = ""),
                                InlineButtonPayload(type = "REQUEST_CONTACT", text = "Phone"),
                                InlineButtonPayload(type = "REQUEST_GEO_LOCATION", text = "Place"),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val rows = checkNotNull(parseChatMessage(payload)?.keyboard).rows

        assertEquals(listOf(InlineButtonKind.Callback, InlineButtonKind.Message), rows[0].map { it.kind })
        assertEquals("CHAT", rows[0][0].type)
        assertEquals(listOf(InlineButtonKind.RequestContact, InlineButtonKind.RequestLocation), rows[1].map { it.kind })
        assertEquals(listOf(1 to 1, 1 to 2), rows[1].map { it.row to it.column })
        assertEquals("REQUEST_CONTACT", rows[1][0].type)
    }

    @Test
    fun `typed message parser builds video media and byte preview`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive(700),
            sender = JsonPrimitive(202),
            time = JsonPrimitive(2_000L),
            attaches = listOf(
                ContentAttachmentPayload(
                    type = "VIDEO",
                    videoId = JsonPrimitive("77"),
                    token = "video-token",
                    width = JsonPrimitive(640),
                    height = JsonPrimitive(360),
                    videoType = JsonPrimitive(1),
                    previewData = JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(255))),
                ),
            ),
        )

        val message = checkNotNull(parseChatMessage(payload))
        val media = message.media.single()

        assertEquals(MediaKind.VIDEO, media.kind)
        assertEquals(77L, media.videoId)
        assertEquals(640, media.width)
        assertTrue(media.isNote)
        assertArrayEquals(byteArrayOf(1, -1), media.previewBytes)
    }

    private fun shared(
        url: String?,
        title: String? = "Title",
        host: String? = null,
        image: String? = null,
    ) = ContentMessagePayload(
        id = JsonPrimitive("900"),
        sender = JsonPrimitive(7),
        time = JsonPrimitive(5L),
        text = "look at this",
        attaches = listOf(
            ContentAttachmentPayload(
                type = "SHARE",
                url = url,
                title = title,
                description = "Description",
                host = host,
                image = image?.let { ContentImagePayload(baseUrl = it) },
            ),
        ),
    )

    @Test
    fun `share attach becomes a link preview`() {
        val message = checkNotNull(parseChatMessage(shared("https://example.com/a", host = "example.com")))

        val preview = checkNotNull(message.linkPreview)
        assertEquals("https://example.com/a", preview.url)
        assertEquals("Title", preview.title)
        assertEquals("Description", preview.description)
        assertEquals("example.com", preview.host)
        assertEquals("look at this", message.text)
    }

    /** The card shows a host even when the server did not name one. */
    @Test
    fun `a preview without a host takes it from the address`() {
        val message = checkNotNull(parseChatMessage(shared("https://news.example.com/x")))

        assertEquals("news.example.com", message.linkPreview?.host)
    }

    @Test
    fun `a share without an address is not a preview`() {
        val message = checkNotNull(parseChatMessage(shared(url = null)))

        assertNull(message.linkPreview)
    }

    /** A previewed link is shown as a card, so it must not also become an italic label. */
    @Test
    fun `a previewed share leaves no attachment placeholder`() {
        val message = checkNotNull(parseChatMessage(shared("https://example.com")))

        assertNull(message.attachPreview)
    }

    @Test
    fun `the preview keeps the image the server resolved`() {
        val message = checkNotNull(
            parseChatMessage(shared("https://example.com", image = "https://cdn.example.com/i.jpg")),
        )

        assertEquals("https://cdn.example.com/i.jpg", message.linkPreview?.imageUrl)
    }

    @Test
    fun `forward carries the original text and its source`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive("900"),
            sender = JsonPrimitive("11"),
            time = JsonPrimitive(5_000L),
            link = MessageLinkPayload(
                type = "FORWARD",
                chatId = JsonPrimitive(77L),
                message = ContentMessagePayload(
                    id = JsonPrimitive(800),
                    sender = JsonPrimitive(42),
                    text = "Исходный текст",
                ),
            ),
        )

        val message = checkNotNull(parseChatMessage(payload))

        assertEquals("Исходный текст", message.text)
        assertEquals(42L, message.forwarded?.senderId)
        assertEquals(77L, message.forwarded?.chatId)
        assertEquals("800", message.forwarded?.messageId)
        assertNull(message.forwarded?.name)
    }

    @Test
    fun `forward from a channel is named by the link`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive("901"),
            sender = JsonPrimitive("11"),
            link = MessageLinkPayload(
                type = "FORWARD",
                chatName = "Komet News",
                chatIconUrl = "https://example.test/icon.jpg",
                message = ContentMessagePayload(
                    id = JsonPrimitive(801),
                    sender = JsonPrimitive(0),
                    type = "CHANNEL",
                    text = "Пост",
                ),
            ),
        )

        val message = checkNotNull(parseChatMessage(payload))

        assertTrue(message.forwarded?.isChannel == true)
        assertEquals("Komet News", message.forwarded?.name)
        assertEquals("https://example.test/icon.jpg", message.forwarded?.avatarUrl)
    }

    @Test
    fun `a forwarded photo keeps the attachment of the original`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive("902"),
            sender = JsonPrimitive("11"),
            link = MessageLinkPayload(
                type = "FORWARD",
                message = ContentMessagePayload(
                    id = JsonPrimitive(802),
                    sender = JsonPrimitive(42),
                    attaches = listOf(
                        ContentAttachmentPayload(type = "PHOTO", baseUrl = "https://example.test/p.jpg"),
                    ),
                ),
            ),
        )

        val message = checkNotNull(parseChatMessage(payload))

        assertEquals(1, message.media.size)
        assertEquals("https://example.test/p.jpg", message.media.first().url)
    }

    @Test
    fun `an answered call is not a missed one`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive("903"),
            sender = JsonPrimitive("11"),
            attaches = listOf(
                ContentAttachmentPayload(
                    type = "CALL",
                    callType = "VIDEO",
                    duration = JsonPrimitive(65_000L),
                    hangupType = "HANGUP",
                ),
            ),
        )

        val message = checkNotNull(parseChatMessage(payload))

        assertTrue(message.call?.isVideo == true)
        assertTrue(message.call?.missed == false)
        assertEquals(65_000L, message.call?.durationMs)
        assertNull(message.attachPreview)
    }

    @Test
    fun `a rejected call reads as missed even with a duration`() {
        val payload = ContentMessagePayload(
            id = JsonPrimitive("904"),
            sender = JsonPrimitive("11"),
            attaches = listOf(
                ContentAttachmentPayload(
                    type = "CALL",
                    duration = JsonPrimitive(4_000L),
                    hangupType = "REJECTED",
                ),
            ),
        )

        val message = checkNotNull(parseChatMessage(payload))

        assertTrue(message.call?.missed == true)
        assertTrue(message.call?.isGroup == false)
    }
}
