package pw.komet.app.data.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadHistoryTest {
    private fun record(fileId: Long, at: Long = fileId) = DownloadRecord(
        accountId = 1L,
        fileId = fileId,
        name = "report-$fileId.pdf",
        sourceName = "Chat",
        size = 1024L,
        downloadedAt = at,
        chatId = 42L,
        messageId = "100$fileId",
        messageTime = 5L,
    )

    @Test
    fun aFileDownloadedAgainMovesToTheTopOnce() {
        val list = listOf(record(1), record(2), record(3))
        val next = DownloadHistory.add(list, record(2, at = 99))
        assertEquals(listOf(2L, 1L, 3L), next.map { it.fileId })
        assertEquals(99L, next.first().downloadedAt)
    }

    @Test
    fun theListKeepsTheNewestTwoHundred() {
        val full = (1L..DownloadHistory.MAX_ENTRIES.toLong()).map { record(it) }
        val next = DownloadHistory.add(full, record(1000))
        assertEquals(DownloadHistory.MAX_ENTRIES, next.size)
        assertEquals(1000L, next.first().fileId)
        assertTrue(next.none { it.fileId == DownloadHistory.MAX_ENTRIES.toLong() })
    }

    @Test
    fun recordsSurviveTheirStoredForm() {
        val list = listOf(record(7), record(8))
        assertEquals(list, DownloadHistory.decode(DownloadHistory.encode(list)))
        assertTrue(DownloadHistory.decode("broken").isEmpty())
    }

    @Test
    fun kindsFollowTheOriginalsExtensions() {
        assertEquals(DownloadKind.GIF, DownloadKind.of("cat.GIF"))
        assertEquals(DownloadKind.VIDEO, DownloadKind.of("clip.mov"))
        assertEquals(DownloadKind.AUDIO, DownloadKind.of("song.flac"))
        assertEquals(DownloadKind.PHOTO, DownloadKind.of("shot.heic"))
        assertEquals(DownloadKind.FILE, DownloadKind.of("notes"))
        assertEquals(DownloadKind.FILE, DownloadKind.of("archive.zip"))
    }
}
