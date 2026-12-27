package pw.komet.app.data.chats

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pw.komet.app.backend.Api
import pw.komet.app.backend.sdk.SdkCalls

data class BotCommand(val botId: Long, val name: String, val description: String) {
    val text: String get() = "/$name"
}

internal fun botCommands(commands: List<kolibri.sdk.BotCommand>): List<BotCommand> =
    commands.mapNotNull { command ->
        val name = command.name.trim().trimStart('/')
        if (name.isEmpty() || name.any(Char::isWhitespace)) return@mapNotNull null
        BotCommand(command.botId.toLongOrNull() ?: return@mapNotNull null, name, command.description.trim())
    }.distinctBy { it.botId to it.name }

data class BotInfo(val about: String?, val commands: List<BotCommand>, val startMessage: String?) {
    companion object {
        internal fun fromSdk(info: kolibri.sdk.BotInfo) = BotInfo(
            about = info.contact?.about?.trim()?.ifEmpty { null }
                ?: info.contact?.description?.trim()?.ifEmpty { null },
            commands = botCommands(info.commands),
            startMessage = info.startMessage?.text?.trim()?.ifEmpty { null },
        )
    }
}

fun interface BotInfoSource {
    suspend fun load(botId: Long): BotInfo
}

class SdkBotInfoSource(private val sdk: SdkCalls) : BotInfoSource {
    override suspend fun load(botId: Long): BotInfo {
        Api.authorized.first { it }
        return BotInfo.fromSdk(sdk.run { botInfo(botId) })
    }
}

class BotInfoRepository(private val source: BotInfoSource) {
    private class Entry {
        val mutex = Mutex()
        var info: BotInfo? = null
    }

    private val entries = ConcurrentHashMap<Long, Entry>()

    suspend fun load(botId: Long): BotInfo? {
        if (botId <= 0L) return null
        val entry = entries.getOrPut(botId) { Entry() }
        return entry.mutex.withLock {
            entry.info ?: try {
                source.load(botId).also { entry.info = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }
}
