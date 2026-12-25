package pw.komet.app.frontend.chats.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pw.komet.app.backend.Api
import pw.komet.app.backend.sdk.SdkCalls

@Immutable
data class BotCommand(val botId: Long, val name: String, val description: String)

fun interface BotCommandSource {
    suspend fun commands(chatId: Long): List<BotCommand>
}

class SdkBotCommands(private val sdk: SdkCalls) : BotCommandSource {
    override suspend fun commands(chatId: Long): List<BotCommand> =
        sdk.run { chatsBotCommands(chatId) }.commands.mapNotNull { command ->
            val name = command.name.trim().removePrefix("/").takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
                ?: return@mapNotNull null
            BotCommand(command.botId.toLongOrNull() ?: 0L, name, command.description.trim())
        }.distinctBy { it.botId to it.name }
}

/**
 * The menu of the chat's bots (`chatsBotCommands`), asked once when the chat opens (deviation from
 * the original, which has none; Telegram's: a "/" typed at the start of the message offers the
 * commands it begins, and the composer's "/" button opens them all). Main thread only.
 */
class BotCommandsState(private val scope: CoroutineScope, private val source: BotCommandSource) {
    var commands by mutableStateOf<List<BotCommand>>(emptyList())
        private set
    var matches by mutableStateOf<List<BotCommand>>(emptyList())
        private set
    private var loadedFor: Long? = null
    private var typed: String = ""

    val available: Boolean get() = commands.isNotEmpty()
    val visible: Boolean get() = matches.isNotEmpty()

    fun load(chatId: Long) {
        if (loadedFor == chatId) return
        loadedFor = chatId
        scope.launch {
            try {
                Api.authorized.first { it }
                commands = source.commands(chatId)
                filter(typed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadedFor = null
            }
        }
    }

    /** Follows the composer: only a lone "/word" at its very start asks for commands. */
    fun follow(text: String) {
        typed = text
        filter(text)
    }

    private fun filter(text: String) {
        matches = commandPrefix(text)?.let { prefix ->
            commands.filter { it.name.startsWith(prefix, ignoreCase = true) }
        }.orEmpty()
    }

    companion object {
        fun commandPrefix(text: String): String? =
            text.takeIf { it.startsWith("/") && it.none(Char::isWhitespace) }?.substring(1)
    }
}

/** The mention panel's look: one row a command, "/name" over its description. */
@Composable
internal fun BotCommandPanel(state: BotCommandsState, onSelect: (BotCommand) -> Unit) {
    val cs = MaterialTheme.colorScheme
    AnimatedVisibility(visible = state.visible, enter = fadeIn(), exit = fadeOut()) {
        LazyColumn(
            modifier = Modifier
                .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(cs.surfaceContainerHighest)
                .border(1.dp, cs.outlineVariant.copy(alpha = 0.3f), RoundedCornerShape(20.dp)),
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            itemsIndexed(state.matches, key = { _, command -> "${command.botId}:${command.name}" }) { index, command ->
                if (index > 0) {
                    HorizontalDivider(
                        Modifier.padding(horizontal = 14.dp),
                        thickness = 1.dp,
                        color = cs.outlineVariant.copy(alpha = 0.18f),
                    )
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onSelect(command) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "/" + command.name,
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (command.description.isNotEmpty()) {
                        Text(
                            text = command.description,
                            color = cs.onSurfaceVariant,
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
