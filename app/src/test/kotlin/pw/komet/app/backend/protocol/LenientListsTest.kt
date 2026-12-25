package pw.komet.app.backend.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pw.komet.app.data.downloads.FileDownloads

@Serializable
private data class Row(val id: Long, val name: String? = null)

private object Rows : LenientListSerializer<Row>(Row.serializer())

@Serializable
private data class Page(
    @Serializable(with = Rows::class)
    val rows: List<Row> = emptyList(),
    @Serializable(with = Rows::class)
    val more: List<Row>? = null,
)

class LenientListsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun aRowThatCannotBeReadIsLeftOutAndTheRestStand() {
        val page = json.decodeFromString<Page>(
            """{"rows":[{"id":1,"name":"a"},{"id":"x"},{"id":3,"name":{}},7,{"id":4}],"more":[{"id":2},{}]}""",
        )
        assertEquals(listOf(1L, 4L), page.rows.map { it.id })
        assertEquals(listOf(2L), page.more?.map { it.id })
    }

    @Test
    fun anAbsentListStaysAbsent() {
        val page = json.decodeFromString<Page>("""{"rows":[]}""")
        assertTrue(page.rows.isEmpty())
        assertNull(page.more)
    }

    @Test
    fun aVoiceWaveIsThinnedToWhatTheBubbleDraws() {
        val short = ContentAttachmentPayload(wave = JsonArray(List(80) { JsonPrimitive(it) }))
        assertEquals(List(80) { it }, short.waveAmplitudes())

        val huge = ContentAttachmentPayload(wave = JsonArray(List(100_000) { JsonPrimitive(it % 256) }))
        assertEquals(200, huge.waveAmplitudes().size)
        assertEquals(200, ContentAttachmentPayload(wave = JsonPrimitive("z".repeat(50_000))).waveAmplitudes().size)
    }

    @Test
    fun aPackageIsNeverHandedToTheInstaller() {
        assertTrue(FileDownloads.installable("update.APK"))
        assertTrue(FileDownloads.installable("bundle.xapk"))
        assertTrue(!FileDownloads.installable("report.pdf"))
        assertTrue(!FileDownloads.installable("apk"))
    }
}
