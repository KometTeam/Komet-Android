package pw.komet.app.frontend.chats.chat

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.backend.protocol.ContentAttachmentPayload
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.backend.protocol.VideoPlayResponse
import pw.komet.app.data.media.FileAddress
import pw.komet.app.data.media.FileAddressSource
import pw.komet.app.data.media.VideoPlaySource
import pw.komet.app.data.media.VideoSources
import pw.komet.app.frontend.chats.chat.autoplay.AutoplayClip

class CommentMediaRoutingTest {
    private val channel = -14L
    private val postId = 35L
    private val commentId = 42L

    private fun comment(vararg attachments: ContentAttachmentPayload): ChatMessage {
        val timeline = CommentTimeline(1L, postId)
        timeline.merge(ContentMessagePayload(id = JsonPrimitive(commentId), attaches = attachments.toList()))
        return timeline.snapshot().single()
    }

    @Test
    fun videosAndRoundNotesResolveWithTheirOwnTokenAndCommentWhileThePostStaysOrdinary() = runTest {
        val first = ContentAttachmentPayload(
            type = "VIDEO", videoId = JsonPrimitive(26), token = "first", duration = JsonPrimitive(4000),
        )
        val second = first.copy(videoId = JsonPrimitive(27), token = "second")
        val album = comment(first, second)
        val note = comment(first.copy(videoId = JsonPrimitive(28), videoType = JsonPrimitive(1), token = null))
        val post = requireNotNull(parseChatMessage(ContentMessagePayload(id = JsonPrimitive(postId), attaches = listOf(first))))
        val calls = mutableListOf<List<Any?>>()
        val previous = VideoSources.source
        try {
            VideoSources.source = VideoPlaySource { chat, message, video, token, post ->
                calls += listOf(chat, post, message, video, token)
                VideoPlayResponse(mp4_720 = "video.mp4")
            }
            val clip = AutoplayClip.of(album.id, album.media[1]) as AutoplayClip.Video
            assertEquals("video.mp4", clip.media.videoSources(channel, clip.messageId)["720p"])
            album.media[0].videoSources(channel, album.id)
            val round = note.media.single()
            assertTrue(round.isNote && round.canResolveVideo)
            round.videoSources(channel, note.id)
            post.media.single().videoSources(channel, post.id)
            assertNotEquals(AutoplayClip.of(post.id, post.media.single())?.key, AutoplayClip.of(album.id, album.media.first())?.key)
            assertFalse(clip.toString().contains("second"))
            assertEquals(
                listOf(
                    listOf(channel, postId, commentId, 27L, "second"),
                    listOf(channel, postId, commentId, 26L, "first"),
                    listOf(channel, postId, commentId, 28L, null),
                    listOf(channel, null, postId, 26L, "first"),
                ),
                calls,
            )
        } finally {
            VideoSources.source = previous
        }
    }

    @Test
    fun aMissingCommentTokenIsAllowedButNeverBorrowedFromAnotherVideo() {
        val video = ContentAttachmentPayload(type = "VIDEO", videoId = JsonPrimitive(1), duration = JsonPrimitive(5000))
        val album = comment(video.copy(videoId = JsonPrimitive(2), token = "other"), video)
        val missing = album.media.last()
        assertNull(missing.videoToken)
        assertTrue(AutoplayClip.of(album.id, missing) is AutoplayClip.Video)
        assertNull(AutoplayClip.of("35", parseMedia(listOf(video)).single()))
    }

    @Test
    fun fileRequestsResolveOnlyOnDownloadAndKeepTheParentPostSeparate() = runTest {
        val file = ContentAttachmentPayload(type = "FILE", fileId = JsonPrimitive(99), name = "test.pdf")
        val row = comment(file)
        val post = requireNotNull(parseChatMessage(ContentMessagePayload(id = JsonPrimitive(postId), attaches = listOf(file))))
        val calls = mutableListOf<List<Long?>>()
        val previous = FileAddress.source
        try {
            FileAddress.source = FileAddressSource { chat, message, id, post ->
                calls += listOf(chat, post, message, id)
                "file.pdf"
            }
            val request = requireNotNull(row.file).downloadRequest(1L, channel, row, "Channel")
            assertTrue(calls.isEmpty())
            assertEquals("file.pdf", request.resolveUrl())
            requireNotNull(post.file).downloadRequest(1L, channel, post, "").resolveUrl()
            assertEquals(listOf(listOf(channel, postId, commentId, 99L), listOf(channel, null, postId, 99L)), calls)
        } finally {
            FileAddress.source = previous
        }
    }
}
