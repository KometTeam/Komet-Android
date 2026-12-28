package pw.komet.app.data.chats

import kolibri.sdk.Ksdk
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.media.PickedMediaStore

class CommentAttachmentTest {
    @Test
    fun anOfflineColdStartWaitsForRestoreButReconnectGoesStraightToTheSdk() = runTest {
        val state = MutableStateFlow(Ksdk.STATE_IDLE)
        val send = launch(start = CoroutineStart.UNDISPATCHED) { awaitCommentSession(state) }
        assertTrue(send.isActive)
        state.value = Ksdk.STATE_CONNECTING
        send.join()
        state.value = Ksdk.STATE_RECONNECTING
        awaitCommentSession(state)
    }

    @Test
    fun mediaUsesTheThreadShapeAndOmitsAnEmptyCaptionAndAutomaticAuthor() {
        for (kind in CommentMedia.Kind.entries) {
            val data = commentMediaData(listOf(kind to "/work/a"), "", null)
            assertEquals(
                Json.parseToJsonElement("""{"attachments":[{"${kind.name.lowercase()}":"/work/a"}]}"""),
                Json.parseToJsonElement(data),
            )
        }
        val data = commentMediaData(listOf(CommentMedia.Kind.File to "/work/a\"b"), "one\ntwo", false)
        assertEquals(
            Json.parseToJsonElement("""{"attachments":[{"file":"/work/a\"b"}],"caption":"one\ntwo","author":"user"}"""),
            Json.parseToJsonElement(data),
        )
        val channel = commentMediaData(listOf(CommentMedia.Kind.Video to "/work/movie"), "", true)
        assertEquals("\"channel\"", Json.parseToJsonElement(channel).jsonObject["author"].toString())
        assertEquals(
            Json.parseToJsonElement("""{"sticker_id":9007199254740993,"author":"user"}"""),
            Json.parseToJsonElement(commentStickerData(9007199254740993, false)),
        )
    }

    @Test
    fun anAlbumKeepsGalleryOrderAndSharesOneCaptionAndAuthor() {
        val album = listOf(
            CommentMedia.Kind.Photo to "/a.jpg",
            CommentMedia.Kind.Video to "/b.mp4",
            CommentMedia.Kind.Photo to "/c.jpg",
        )
        val data = commentMediaData(album, "Trip", true)
        assertEquals(
            Json.parseToJsonElement("""{"attachments":[{"photo":"/a.jpg"},{"video":"/b.mp4"},{"photo":"/c.jpg"}],"caption":"Trip","author":"channel"}"""),
            Json.parseToJsonElement(data),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun anEleventhItemCannotBeSubmittedToTheSdk() {
        commentMediaData(List(11) { CommentMedia.Kind.Photo to "/$it.jpg" }, "", null)
    }

    @Test
    fun aDocumentKeepsItsNameButCannotChooseTheUploadDirectory() {
        assertEquals("май.pdf", PickedMediaStore.commentFileName("../../май.pdf"))
        assertEquals("final.txt", PickedMediaStore.commentFileName("..\\final.txt"))
        assertNull(PickedMediaStore.commentFileName(".."))
        assertNull(PickedMediaStore.commentFileName(".\u0000."))
        assertNull(PickedMediaStore.commentFileName("я".repeat(128)))
    }
}
