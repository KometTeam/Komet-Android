package pw.komet.app.data.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatWallpapersTest {
    @Test
    fun entriesSurviveTheirStoredForm() {
        val entries = mapOf(
            "7:0" to ChatWallpaper.Photo("/files/chat_wallpapers/7_0_1.jpg", WallpaperSettings(dim = 0.35f, blur = true, motion = false, offsetX = -0.5f)),
            "7:42" to ChatWallpaper.None,
        )
        assertEquals(entries, ChatWallpapers.decode(ChatWallpapers.encode(entries)))
    }

    @Test
    fun theOriginalsKeysAreRead() {
        val decoded = ChatWallpapers.decode("""{"1:5":{"path":"/a.img","dim":0.2,"blur":false,"motion":true,"offsetX":0}}""")
        assertEquals(ChatWallpaper.Photo("/a.img", WallpaperSettings(dim = 0.2f, motion = true)), decoded["1:5"])
    }

    @Test
    fun brokenOrForeignEntriesAreSkipped() {
        assertTrue(ChatWallpapers.decode("not json").isEmpty())
        assertTrue(ChatWallpapers.decode("""{"1:5":{"theme":"komet"},"1:6":{"path":""}}""").isEmpty())
    }
}
