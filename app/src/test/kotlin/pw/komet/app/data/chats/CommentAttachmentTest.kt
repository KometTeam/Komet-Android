package pw.komet.app.data.chats

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pw.komet.app.data.media.CommentMedia
import pw.komet.app.data.media.PickedMediaStore

class CommentAttachmentTest {
    @Test
    fun mediaUsesTheThreadShapeAndOmitsAnEmptyCaptionAndAutomaticAuthor() {
        for (kind in CommentMedia.Kind.entries) {
            val data = commentMediaData(kind, "/work/a", "", null)
            assertEquals(
                Json.parseToJsonElement("""{"attachments":[{"${kind.name.lowercase()}":"/work/a"}]}"""),
                Json.parseToJsonElement(data),
            )
        }
        val data = commentMediaData(CommentMedia.Kind.File, "/work/a\"b", "one\ntwo", false)
        assertEquals(
            Json.parseToJsonElement("""{"attachments":[{"file":"/work/a\"b"}],"caption":"one\ntwo","author":"user"}"""),
            Json.parseToJsonElement(data),
        )
        val channel = commentMediaData(CommentMedia.Kind.Video, "/work/movie", "", true)
        assertEquals("\"channel\"", Json.parseToJsonElement(channel).jsonObject["author"].toString())
        assertEquals(
            Json.parseToJsonElement("""{"sticker_id":9007199254740993,"author":"user"}"""),
            Json.parseToJsonElement(commentStickerData(9007199254740993, false)),
        )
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
