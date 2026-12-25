package pw.komet.app.data.chats

import org.junit.Assert.assertEquals
import org.junit.Test

class FoldersRepositoryTest {
    @Test
    fun movedFoldersTakeTheirOldPlacesAroundTheAllChatsFolder() {
        val stored = listOf("all.chat.folder", "a", "b", "c")
        assertEquals(
            listOf("all.chat.folder", "c", "a", "b"),
            FoldersRepository.splice(stored, listOf("c", "a", "b")),
        )
    }

    @Test
    fun unknownFoldersGoLastAndDuplicatesAreDropped() {
        assertEquals(
            listOf("all.chat.folder", "b", "a", "new"),
            FoldersRepository.splice(listOf("all.chat.folder", "a", "a", "b"), listOf("b", "a", "new")),
        )
    }
}
