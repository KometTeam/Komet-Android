package pw.komet.app.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun photo(name: String) = PendingAttachment(PendingAttachmentKind.PHOTO, "file:///$name", name)
private fun video(name: String) = PendingAttachment(PendingAttachmentKind.VIDEO, "file:///$name", name)
private fun file(name: String) = PendingAttachment(PendingAttachmentKind.FILE, "file:///$name", name)

/** The split is the original's `sendPhotos`; each rule here is one of its branches. */
class AttachmentBatchesTest {
    @Test
    fun photosTravelTogetherAsOneAlbumWithTheCaption() {
        val batches = AttachmentBatches.split(listOf(photo("a"), photo("b"), photo("c")), "hi")

        assertEquals(listOf(AttachmentBatch("hi", listOf(photo("a"), photo("b"), photo("c")))), batches)
    }

    @Test
    fun everyVideoIsAMessageOfItsOwnAndGoesFirst() {
        val batches = AttachmentBatches.split(listOf(photo("a"), video("v1"), photo("b"), video("v2")), "")

        assertEquals(
            listOf(
                AttachmentBatch("", listOf(video("v1"))),
                AttachmentBatch("", listOf(video("v2"))),
                AttachmentBatch("", listOf(photo("a"), photo("b"))),
            ),
            batches,
        )
    }

    @Test
    fun theCaptionStaysWithTheAlbumWhenVideosComeAlong() {
        val batches = AttachmentBatches.split(listOf(video("v"), photo("a")), "look")

        assertEquals("", batches.first { video("v") in it.attachments }.caption)
        assertEquals("look", batches.first { photo("a") in it.attachments }.caption)
    }

    @Test
    fun withoutAnAlbumTheCaptionGoesToTheFirstVideoOnly() {
        val batches = AttachmentBatches.split(listOf(video("v1"), video("v2")), "look")

        assertEquals(listOf("look", ""), batches.map { it.caption })
    }

    @Test
    fun aFileIsAlwaysAlone() {
        val batches = AttachmentBatches.split(listOf(file("a.pdf"), file("b.zip")), "")

        assertEquals(listOf(listOf(file("a.pdf")), listOf(file("b.zip"))), batches.map { it.attachments })
    }

    @Test
    fun theCaptionIsSentExactlyOnce() {
        val batches = AttachmentBatches.split(
            listOf(video("v"), photo("a"), file("f"), photo("b")),
            "once",
        )

        assertEquals(1, batches.count { it.caption == "once" })
    }

    @Test
    fun nothingPickedIsNothingSent() {
        assertTrue(AttachmentBatches.split(emptyList(), "orphan").isEmpty())
    }
}
