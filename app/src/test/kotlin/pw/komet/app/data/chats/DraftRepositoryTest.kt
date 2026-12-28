package pw.komet.app.data.chats

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pw.komet.app.core.database.KometDatabase

private const val ACCOUNT = 1000L
private const val OTHER_ACCOUNT = 2000L
private const val CHAT = 7L

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class DraftRepositoryTest {
    private lateinit var database: KometDatabase
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KometDatabase::class.java,
        ).allowMainThreadQueries().build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() = runBlocking {
        scope.coroutineContext.job.cancelAndJoin()
        database.close()
    }

    private suspend fun <T : Any> await(block: suspend () -> T?): T =
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                var value = block()
                while (value == null) {
                    delay(20)
                    value = block()
                }
                value
            }
        }

    private fun repository(accountId: Long = ACCOUNT) =
        DraftRepository(scope, accountId, database)

    @Test
    fun aSavedDraftIsReadableAgain() = runTest {
        val drafts = repository()

        drafts.save(CHAT, "unsent text")

        assertEquals("unsent text", await { drafts.draft(CHAT) })
    }

    @Test
    fun aDraftSurvivesANewRepositoryInstance() = runTest {
        repository().save(CHAT, "still here")
        await { repository().draft(CHAT) }

        assertEquals("still here", repository().draft(CHAT))
    }

    @Test
    fun savingBlankTextRemovesTheDraft() = runTest {
        val drafts = repository()
        drafts.save(CHAT, "something")
        await { drafts.draft(CHAT) }

        drafts.save(CHAT, "   ")

        await { if (drafts.draft(CHAT) == null) Unit else null }
        assertNull(drafts.draft(CHAT))
    }

    @Test
    fun clearingRemovesTheDraft() = runTest {
        val drafts = repository()
        drafts.save(CHAT, "typed")
        await { drafts.draft(CHAT) }

        drafts.clear(CHAT)

        await { if (drafts.draft(CHAT) == null) Unit else null }
        assertNull(drafts.draft(CHAT))
    }

    @Test
    fun rapidTypingCollapsesIntoASingleWrite() = runTest {
        val drafts = repository()

        "typing".forEachIndexed { index, _ -> drafts.save(CHAT, "typing".take(index + 1)) }

        assertEquals("typing", await { drafts.draft(CHAT) })
        assertEquals(
            "typing",
            database.drafts().draft(ACCOUNT, CHAT)?.text,
        )
    }

    @Test
    fun theObservedMapIsKeyedByChat() = runTest {
        val drafts = repository()

        drafts.save(1L, "one")
        drafts.save(2L, "two")

        val map = await { drafts.drafts.value.takeIf { it.size == 2 } }
        assertEquals(mapOf(1L to "one", 2L to "two"), map.mapValues { it.value.text })
        assertEquals(database.drafts().draft(ACCOUNT, 1L), map[1L])
    }

    @Test
    fun draftsOfDifferentAccountsDoNotMix() = runTest {
        repository(ACCOUNT).save(CHAT, "mine")
        repository(OTHER_ACCOUNT).save(CHAT, "theirs")
        await { repository(OTHER_ACCOUNT).draft(CHAT) }

        assertEquals("mine", repository(ACCOUNT).draft(CHAT))
        assertEquals("theirs", repository(OTHER_ACCOUNT).draft(CHAT))
    }
}
