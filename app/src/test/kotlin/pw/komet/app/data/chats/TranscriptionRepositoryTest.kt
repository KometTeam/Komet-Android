package pw.komet.app.data.chats

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import pw.komet.app.backend.Api
import pw.komet.app.frontend.chats.chat.BotCommandsState
import pw.komet.app.frontend.chats.chat.compactCount

class TranscriptionRepositoryTest {
    private val asked = ArrayList<Triple<Long, Long, Long>>()
    private val answers = ArrayDeque<Pair<TranscriptionStatus, String?>>()
    private val source = TranscriptionSource { chat, message, media ->
        asked += Triple(chat, message, media)
        answers.removeFirst()
    }

    @Before
    fun signIn() = Api.setAuthorized(true)

    @After
    fun signOut() = Api.setAuthorized(false)

    @Test
    fun aTapAsksOnceThenOpensAndClosesTheText() = runTest {
        val repository = TranscriptionRepository(backgroundScope, source)
        answers += TranscriptionStatus.Ready to "привет"

        repository.toggle(5, 100, 7)
        runCurrent()
        assertEquals(Transcript(TranscriptionStatus.Ready, "привет", expanded = true), repository.items.value["5:100"])
        repository.toggle(5, 100, 7)
        assertFalse(repository.items.value.getValue("5:100").expanded)
        repository.toggle(5, 100, 7)
        assertTrue(repository.items.value.getValue("5:100").expanded)
        assertEquals(listOf(Triple(5L, 100L, 7L)), asked)
    }

    @Test
    fun aTextStillInTheWorksArrivesByPushAndStopsTheRechecks() = runTest {
        val repository = TranscriptionRepository(backgroundScope, source, recheckMillis = 1_000)
        answers += TranscriptionStatus.Processing to null

        repository.toggle(5, 100, 7)
        runCurrent()
        assertEquals(TranscriptionStatus.Processing, repository.items.value.getValue("5:100").status)
        val push = TranscriptPush.of(
            buildJsonObject {
                put("chatId", 5)
                put("messageId", 100)
                put("mediaId", 7)
                put("transcriptionStatus", 1)
                put("transcription", JsonPrimitive("готово"))
            },
        )!!
        repository.apply(push)
        advanceTimeBy(5_000)
        assertEquals(Transcript(TranscriptionStatus.Ready, "готово", expanded = true), repository.items.value["5:100"])
        assertEquals(1, asked.size)
    }

    @Test
    fun aFailureIsShownAndAskedAgainOnTheNextTap() = runTest {
        val repository = TranscriptionRepository(backgroundScope, source)
        answers += TranscriptionStatus.Failed to null
        answers += TranscriptionStatus.Ready to ""

        repository.toggle(5, 100, 7)
        runCurrent()
        assertEquals(TranscriptionStatus.Failed, repository.items.value.getValue("5:100").status)
        repository.toggle(5, 100, 7)
        runCurrent()
        assertEquals(Transcript(TranscriptionStatus.Ready, "", expanded = true), repository.items.value["5:100"])
        assertEquals(2, asked.size)
    }

    @Test
    fun countsAreCompactAsTheOriginalWritesThem() {
        assertEquals("999", compactCount(999))
        assertEquals("1K", compactCount(1_000))
        assertEquals("1,2K", compactCount(1_249))
        assertEquals("12,3K", compactCount(12_345))
        assertEquals("1M", compactCount(999_960))
        assertEquals("1,5M", compactCount(1_500_000))
    }

    @Test
    fun onlyALoneSlashWordAtTheStartAsksForCommands() {
        assertEquals("", BotCommandsState.commandPrefix("/"))
        assertEquals("sta", BotCommandsState.commandPrefix("/sta"))
        assertNull(BotCommandsState.commandPrefix("/start now"))
        assertNull(BotCommandsState.commandPrefix("hi /start"))
    }
}
