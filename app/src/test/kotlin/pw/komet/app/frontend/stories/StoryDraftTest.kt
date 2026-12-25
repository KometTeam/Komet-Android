package pw.komet.app.frontend.stories

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pw.komet.app.backend.protocol.ProtocolJson
import pw.komet.app.data.stories.StoryAudience

class StoryDraftTest {
    @Test
    fun aPreparedStoryAndAnUnconfirmedSendOnlyRestoreForTheirOwner() {
        val draft = StoryDraftForm(
            accountId = 42, source = "file:///cache/story.jpg", audience = StoryAudience.Everyone,
            hours = 6, exclusions = listOf(7), stickers = listOf(StorySticker("https://example.com", "Example")),
            cid = 19, awaitingConfirmation = true, publishSheetOpen = true,
        )
        val saved = ProtocolJson.encodeToString(StoryDraftForm.serializer(), draft)
        assertEquals(draft, restoreStoryDraft(saved, 42))
        assertNull(restoreStoryDraft(saved, 99))
    }

    @Test
    fun previousDraftsWithoutThePublicationStepRestoreInTheEditor() {
        val saved = """{"accountId":42,"source":"file:///cache/previous.jpg","hours":12}"""
        val expected = StoryDraftForm(accountId = 42, source = "file:///cache/previous.jpg", hours = 12, publishSheetOpen = false)
        assertEquals(expected, restoreStoryDraft(saved, 42))
    }
}
