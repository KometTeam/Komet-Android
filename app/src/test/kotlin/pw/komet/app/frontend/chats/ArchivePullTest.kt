package pw.komet.app.frontend.chats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchivePullTest {
    @Test
    fun theFirstStepsGoAtTheStartingResistance() {
        assertEquals(4f * 0.45f, ArchivePullResistance.resisted(0f, 4f), 0.0001f)
    }

    @Test
    fun theCellStiffensTowardTheRowAndStopsPastIt() {
        val early = ArchivePullResistance.resisted(0f, 40f)
        val late = ArchivePullResistance.resisted(50f, 40f)
        assertTrue(late < early)
        assertEquals(0f, ArchivePullResistance.resisted(60f + 72f, 40f), 0.0001f)
    }

    @Test
    fun aLongPullNeverGoesPastTheOverpullLimit() {
        val total = ArchivePullResistance.resisted(0f, 5000f)
        assertTrue(total < 60f + 72f)
        assertTrue(total > 60f)
    }
}
