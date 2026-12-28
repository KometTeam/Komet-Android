package pw.komet.app.frontend.chats.chat.viewer

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.ContentMessagesResponse
import pw.komet.app.frontend.chats.chat.MediaAttach
import pw.komet.app.frontend.chats.chat.MediaKind
import pw.komet.app.frontend.chats.chat.parseMedia
import pw.komet.app.frontend.chats.info.SharedContentItem
import pw.komet.app.frontend.chats.info.SharedContentKind
import pw.komet.app.frontend.chats.info.SharedContentPage
import pw.komet.app.frontend.chats.info.parseSharedContentPage

class MediaFeedTest {
    @Test
    fun aCommentOpensTheTappedAlbumItemAndLoadsVideoWithoutFetchingChannelPosts() = runTest {
        val source = object : MediaViewerSource {
            override fun newFeed(chatId: Long): MediaFeed = error("no channel feed for a comment")
            override suspend fun caption(chatId: Long, raw: String?) = raw
            override fun senderName(senderId: Long) = null
            override suspend fun videoSources(chatId: Long, messageId: String, media: MediaAttach): Map<String, String> {
                assertEquals(-14L, chatId)
                assertEquals(35L, media.commentPostId)
                assertEquals("42", messageId)
                assertEquals(27L, media.videoId)
                assertEquals("second", media.videoToken)
                return mapOf("720" to "video.mp4")
            }
        }
        val videos = parseMedia(
            listOf(
                ContentAttachmentPayload(type = "VIDEO", videoId = JsonPrimitive(26L), token = "first"),
                ContentAttachmentPayload(type = "VIDEO", videoId = JsonPrimitive(27L), token = "second"),
            ),
            commentPostId = 35L,
        )
        val request = MediaViewerRequest(
            -14L, "42", 1L, 123L, "album", videos, 1, null, null, useChatFeed = false,
        )
        val state = MediaViewerState(request, source)
        assertFalse(state.feedPending)
        state.loadFeed()
        assertEquals(2, state.count)
        assertEquals(2, state.position)
        assertEquals("video.mp4", state.videoSources(requireNotNull(state.current))["720"])
        state.onPageShown(1)
        assertEquals("26", state.current?.media?.identity)
    }

    private class FakeChat(private val newestFirst: List<SharedContentItem>, private val total: Int) {
        val anchors = mutableListOf<Pair<String, Boolean>>()

        fun feed() = MediaFeed(
            resolveAnchor = { newestFirst.firstOrNull()?.messageId },
            fetchPage = { anchor, initial ->
                anchors += anchor to initial
                val at = newestFirst.indexOfFirst { it.messageId == anchor }.coerceAtLeast(0)
                val from = if (initial) 0 else at + 1
                SharedContentPage(newestFirst.drop(from).take(PAGE), total)
            },
        )
    }

    @Test
    fun aSourceCursorIsFollowedPastAPageWithNothingToShow() = runTest {
        val all = items(6)
        val pages = mapOf(
            "first" to SharedContentPage(all.take(3), 6, next = "c1"),
            "c1" to SharedContentPage(emptyList(), 6, next = "c2"),
            "c2" to SharedContentPage(all.drop(3), 6, next = null, end = true),
        )
        val asked = mutableListOf<String>()
        val feed = MediaFeed(
            resolveAnchor = { "first" },
            fetchPage = { anchor, _ -> asked += anchor; pages.getValue(anchor) },
        )

        val snapshot = feed.find(key(5), time(5))

        assertEquals(listOf("first", "c1", "c2"), asked)
        assertEquals(6, snapshot!!.items.size)
        assertTrue(feed.loadMore().reachedEnd)
        assertEquals(3, asked.size)
    }

    @Test
    fun findWalksBackwardsUntilTheMediaTurnsUp() = runTest {
        val chat = FakeChat(items(10), total = 10)
        val snapshot = chat.feed().find(key(7), time(7))

        assertNotNull(snapshot)
        assertEquals(listOf("m0" to true, "m2" to false, "m5" to false), chat.anchors)
        assertEquals(9, snapshot!!.items.size)
        assertEquals(10, snapshot.total)
        assertFalse(snapshot.reachedEnd)
    }

    @Test
    fun findStopsOncePastTheMessageTime() = runTest {
        val chat = FakeChat(items(30), total = 30)
        val missing = "forwarded:PHOTO:x"

        assertNull(chat.feed().find(missing, time(4)))
        assertEquals(2, chat.anchors.size)
    }

    @Test
    fun loadMoreReachesTheEndAndCountsWhatItSaw() = runTest {
        val chat = FakeChat(items(4), total = 99)
        val feed = chat.feed()
        feed.find(key(0), time(0))
        feed.loadMore()
        val last = feed.loadMore()

        assertTrue(last.reachedEnd)
        assertEquals(4, last.total)
        assertEquals((0 until 4).map(::key), last.items.map { it.key })
    }

    @Test
    fun feedPagesReverseEachAlbumSoItReadsLeftToRightInTheReversedPager() {
        val feed = listOf(item(1, "a"), item(1, "b"), item(2, "c"), item(3, "d"), item(3, "e"))

        assertEquals(
            listOf("m1:PHOTO:b", "m1:PHOTO:a", "m2:PHOTO:c", "m3:PHOTO:e", "m3:PHOTO:d"),
            feedViewerItems(feed).map { it.id },
        )
    }

    @Test
    fun localPagesMatchTheFeedKeysOfTheSameAttachments() {
        val photo = ContentAttachmentPayload(type = "PHOTO", photoId = JsonPrimitive(11L), baseUrl = "https://example.invalid/p.jpg")
        val video = ContentAttachmentPayload(type = "VIDEO", videoId = JsonPrimitive(22L), token = "t", thumbnail = "https://example.invalid/v.jpg")
        val message = ContentMessagePayload(
            id = JsonPrimitive(500L),
            sender = JsonPrimitive(7L),
            time = JsonPrimitive(5_000L),
            attaches = listOf(photo, video),
        )
        val feed = parseSharedContentPage(ContentMessagesResponse(messages = listOf(message)), SharedContentKind.MEDIA)
        val local = localViewerItems("500", 7L, 5_000L, null, parseMedia(listOf(photo, video)))

        assertEquals(feedViewerItems(feed.items).map { it.id }, local.map { it.id })
        assertEquals(listOf(MediaKind.VIDEO, MediaKind.PHOTO), local.map { it.media.kind })
    }

    @Test
    fun mediaWithoutIdentityStaysLocal() {
        val pending = media(identity = null)

        assertNull(mediaFeedKey("temp_1", pending))
        assertEquals("local:temp_1:0", localViewerItems("temp_1", 1L, 1L, null, listOf(pending)).single().id)
    }

    private fun items(count: Int): List<SharedContentItem> = (0 until count).map { at ->
        SharedContentItem(
            key = key(at),
            messageId = "m$at",
            senderId = 1L,
            time = time(at),
            text = null,
            kind = SharedContentKind.MEDIA,
            media = media("p$at"),
        )
    }

    private fun item(message: Int, identity: String) = SharedContentItem(
        key = "m$message:PHOTO:$identity",
        messageId = "m$message",
        senderId = 1L,
        time = 10_000L - message,
        text = null,
        kind = SharedContentKind.MEDIA,
        media = media(identity),
    )

    private fun media(identity: String?) = MediaAttach(
        kind = MediaKind.PHOTO,
        url = "https://example.invalid/$identity.jpg",
        previewBytes = null,
        width = 0,
        height = 0,
        videoId = 0L,
        videoToken = null,
        thumbnailUrl = null,
        durationMs = 0L,
        isNote = false,
        identity = identity,
    )

    private fun key(at: Int) = "m$at:PHOTO:p$at"

    private fun time(at: Int) = 100_000L - at * 1_000L

    private companion object {
        const val PAGE = 3
    }
}
