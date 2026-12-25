package pw.komet.app.data.stories

import org.junit.Assert.assertEquals
import org.junit.Test
import kolibri.sdk.StoryOwner as SdkStoryOwner
import kolibri.sdk.StoryPreview as SdkStoryPreview

class SdkStorySourceTest {
    @Test
    fun anSdkPreviewReadsAsTheServersOne() {
        val preview = SdkStoryPreview(
            owner = SdkStoryOwner(kind = "channel", id = "-42"),
            totalCount = 3,
            readCount = 1,
            updateTime = "1700000000000",
            lastStoryExpirationTime = "1700086400000",
        )

        val parsed = StoryParser.preview(SdkStorySource.preview(preview))!!

        assertEquals(StoryOwner(-42, 2), parsed.owner)
        assertEquals(2, parsed.unreadCount)
        assertEquals(1700000000000, parsed.updateTime)
        assertEquals(1700086400000, parsed.lastStoryExpirationTime)
    }

    @Test
    fun anOwnerIsNamedByKindForTheSdk() {
        assertEquals("""{"kind":"user","id":"7"}""", SdkStorySource.owner(StoryOwner(7)).toString())
        assertEquals("""{"kind":"chat","id":"-5"}""", SdkStorySource.owner(StoryOwner(-5, 1)).toString())
    }
}
