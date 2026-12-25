package pw.komet.app.data.chats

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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import pw.komet.app.backend.protocol.ServerPush

private const val ACCOUNT = 1000L
private const val CHAT = 7L
private const val PEER = 2000L

class ChatActivityRepositoryTest {
    private lateinit var scope: CoroutineScope
    private lateinit var repository: ChatActivityRepository

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        repository = ChatActivityRepository(scope, ACCOUNT, send = { _, _ -> })
    }

    @After
    fun tearDown() = runBlocking {
        scope.coroutineContext.job.cancelAndJoin()
    }

    /** The repository only reacts to pushes, so the test feeds it the same way Api does. */
    private fun push(userId: Long, type: String = "TYPING", chatId: Long = CHAT) =
        repository.accept(ServerPush.Typing(chatId, userId, type))

    private suspend fun <T : Any> await(block: suspend () -> T?): T =
        withContext(Dispatchers.Default) {
            withTimeout(10_000) {
                var value = block()
                while (value == null) {
                    delay(50)
                    value = block()
                }
                value
            }
        }

    @Test
    fun aTypingNoticeShowsUpForThatChat() = runTest {
        push(PEER)

        val activity = await { repository.activityIn(CHAT) }
        assertEquals(ChatActivityKind.Typing, activity.kind)
        assertEquals(listOf(PEER), activity.userIds)
    }

    @Test
    fun aStickerNoticeIsADifferentKind() = runTest {
        push(PEER, type = "STICKER")

        assertEquals(ChatActivityKind.Sticker, await { repository.activityIn(CHAT) }.kind)
    }

    @Test
    fun ourOwnTypingIsIgnored() = runTest {
        push(ACCOUNT)

        withContext(Dispatchers.Default) { delay(200) }
        assertNull(repository.activityIn(CHAT))
    }

    @Test
    fun severalPeopleTypingAreKeptTogether() = runTest {
        push(PEER)
        push(3000L)

        val activity = await { repository.activityIn(CHAT)?.takeIf { it.userIds.size == 2 } }
        assertEquals(setOf(PEER, 3000L), activity.userIds.toSet())
    }

    @Test
    fun chatsDoNotShareTheirTypists() = runTest {
        push(PEER, chatId = CHAT)
        push(3000L, chatId = 8L)

        assertEquals(listOf(PEER), await { repository.activityIn(CHAT) }.userIds)
        assertEquals(listOf(3000L), await { repository.activityIn(8L) }.userIds)
    }

    @Test
    fun aNoticeLapsesOnItsOwnBecauseTheServerNeverSaysStopped() = runTest {
        push(PEER)
        await { repository.activityIn(CHAT) }

        await { if (repository.activityIn(CHAT) == null) Unit else null }
        assertNull(repository.activityIn(CHAT))
    }

    @Test
    fun aRepeatedNoticeKeepsItAliveInsteadOfLapsing() = runTest {
        push(PEER)
        withContext(Dispatchers.Default) {
            repeat(4) {
                delay(2_000)
                push(PEER)
            }
        }

        assertTrue(
            "repeats inside the deadline must keep the entry",
            repository.activityIn(CHAT) != null,
        )
    }

    @Test
    fun clearingRemovesOnePersonWithoutTouchingTheOthers() = runTest {
        push(PEER)
        push(3000L)
        await { repository.activityIn(CHAT)?.takeIf { it.userIds.size == 2 } }

        repository.clear(CHAT, PEER)

        assertEquals(listOf(3000L), repository.activityIn(CHAT)?.userIds)
    }
}
