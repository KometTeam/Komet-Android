package pw.komet.app.data.chats

import kolibri.sdk.BotCommand as SdkCommand
import kolibri.sdk.BotInfo as SdkInfo
import kolibri.sdk.BotStartMessage
import kolibri.sdk.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class BotInfoRepositoryTest {
    private val contact = User(
        id = "42",
        about = " About me ",
        description = " Description ",
        phonePresent = false,
        baseUrlPresent = false,
        baseRawUrlPresent = false,
        photoIdPresent = false,
        linkPresent = false,
        optionsPresent = false,
    )

    @Test
    fun profileAndChatShareOrderedCommandsWithOneSlashAndNoArguments() {
        val commands = listOf(
            SdkCommand("42", " /help ", " Help text "),
            SdkCommand("42", "help", "Duplicate"),
            SdkCommand("42", "/", ""),
            SdkCommand("42", "start now", ""),
            SdkCommand("42", "menu", ""),
        )
        val info = BotInfo.fromSdk(SdkInfo("42", contact, commands, BotStartMessage(" Hi!\nWelcome ")))
        assertEquals("About me", info.about)
        assertEquals("Hi!\nWelcome", info.startMessage)
        assertEquals(listOf("/help", "/menu"), info.commands.map { it.text })
        assertEquals("Help text", info.commands.first().description)
        assertEquals(3, botCommands(commands + SdkCommand("43", "help", "")).size)
    }

    @Test
    fun blankFieldsDoNotCreateEmptyCards() {
        val raw = SdkInfo("42", contact.copy(about = " "), emptyList(), BotStartMessage("\n"))
        assertEquals("Description", BotInfo.fromSdk(raw).about)
        assertNull(BotInfo.fromSdk(raw).startMessage)
        assertEquals(BotInfo(null, emptyList(), null), BotInfo.fromSdk(raw.copy(contact = null, startMessage = null)))
    }

    @Test
    fun concurrentReadersShareOneRequestPerBotAndSession() = runTest {
        val calls = mutableListOf<Long>()
        val source = BotInfoSource { id ->
            calls += id
            delay(10)
            BotInfo(id.toString(), emptyList(), null)
        }
        val session = BotInfoRepository(source)
        val chat = async { session.load(42) }
        val profile = async { session.load(42) }
        assertSame(chat.await(), profile.await())
        assertEquals("42", session.load(42)?.about)
        assertEquals("43", session.load(43)?.about)
        assertEquals("42", BotInfoRepository(source).load(42)?.about)
        assertEquals(listOf(42L, 43L, 42L), calls)
    }

    @Test
    fun failuresAndCancellationDoNotPoisonTheCacheButEmptySuccessIsCached() = runTest {
        var calls = 0
        val empty = BotInfo(null, emptyList(), null)
        val repository = BotInfoRepository {
            when (++calls) {
                1 -> error("offline")
                2 -> throw CancellationException()
                else -> empty
            }
        }
        assertNull(repository.load(0))
        assertNull(repository.load(42))
        try {
            repository.load(42)
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {
            assertEquals(2, calls)
        }
        assertSame(empty, repository.load(42))
        assertSame(empty, repository.load(42))
        assertEquals(3, calls)
    }
}
