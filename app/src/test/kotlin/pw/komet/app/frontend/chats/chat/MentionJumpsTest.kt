package pw.komet.app.frontend.chats.chat

import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import pw.komet.app.backend.Api

class MentionJumpsTest {
    @Before
    fun signIn() = Api.setAuthorized(true)

    @After
    fun signOut() = Api.setAuthorized(false)

    @Test
    fun theUnreadMentionsAreVisitedOldestFirst() = runTest {
        fun at(time: Long) = MentionTarget(time shl 16, time)
        val listed = listOf(at(3_000), at(1_000), at(2_000))
        val jumps = MentionJumps(backgroundScope, 5, MentionSource { _, _ -> listed })

        jumps.prime(latest = at(3_000).messageId, readMark = 1_500)
        runCurrent()
        assertEquals(listOf(at(2_000), at(3_000)), jumps.pending)
        assertEquals(at(2_000), jumps.next())
        assertEquals(at(3_000), jumps.next())
        assertNull(jumps.next())
    }

    @Test
    fun aMentionAlreadyReadOffersNothingAndAFailedListOffersTheLatest() = runTest {
        val read = MentionJumps(backgroundScope, 5, MentionSource { _, _ -> error("not asked") })
        read.prime(latest = 7L shl 16, readMark = 8)
        runCurrent()
        assertTrue(read.pending.isEmpty())

        val failing = MentionJumps(backgroundScope, 5, MentionSource { _, _ -> error("refused") })
        val latest = 9L shl 16
        failing.prime(latest = latest, readMark = 8)
        runCurrent()
        assertEquals(listOf(MentionTarget(latest, 9)), failing.pending)
    }
}
