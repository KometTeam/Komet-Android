package pw.komet.app.data.chats

import kolibri.sdk.ChatFolder
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kolibri.sdk.ChatReactionSettings as SdkReactionSettings

class SdkWritesTest {
    @Test
    fun aTypedFolderReadsInTheServersShapeWhenNoRawAnswerCame() {
        val folder = SdkFolders.payload(
            null,
            ChatFolder(id = "f1", title = "Work", include = listOf("12", "x"), favorites = listOf("12"), filters = listOf(3L), options = listOf(2L)),
        )

        assertEquals("f1", folder.resolvedId)
        assertEquals("Work", folder.title)
        assertEquals(setOf(12L), folder.includedChatIds())
        assertEquals(listOf(12L), folder.favoriteIds())
        assertEquals(listOf(JsonPrimitive(3L)), folder.filters)
        assertEquals(listOf(JsonPrimitive(2L)), folder.options)
    }

    @Test
    fun reactionSettingsReadAsTheAppHoldsThem() {
        val off = SdkChatAdmin.settings(SdkReactionSettings(chatId = "5", isActive = false, count = 0, mode = "exclude", reactionIds = emptyList()))
        assertFalse(off.isActive)
        assertEquals(1, off.count)

        val some = SdkChatAdmin.settings(SdkReactionSettings(chatId = "5", isActive = true, count = 3, mode = "exclude", reactionIds = listOf("👍")))
        assertTrue(some.isActive)
        assertEquals(3, some.count)
        assertFalse(some.included)
        assertEquals(listOf("👍"), some.reactionIds)
    }
}
