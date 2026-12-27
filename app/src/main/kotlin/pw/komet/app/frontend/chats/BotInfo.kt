package pw.komet.app.frontend.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import pw.komet.app.R
import pw.komet.app.data.chats.BotCommand
import pw.komet.app.data.chats.BotInfo
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
internal fun rememberBotInfo(botId: Long?): BotInfo? {
    if (botId == null) return null
    val repository = LocalAccountSession.current.botInfo
    var info by remember(repository, botId) { mutableStateOf<BotInfo?>(null) }
    LaunchedEffect(repository, botId) { info = repository.load(botId) }
    return info
}

private val CardInset = 16.dp
private val CardGap = 8.dp
private val GreetingWidth = 320.dp

@Composable
internal fun BotGreetingCard(message: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxSize().padding(CardInset),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.widthIn(max = GreetingWidth),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHighest),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(CardInset),
                verticalArrangement = Arrangement.spacedBy(CardGap),
            ) {
                Text(
                    stringResource(R.string.bot_greeting_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = UnboundedFontFamily,
                    color = colors.onSurface,
                )
                Text(message, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            }
        }
    }
}

@Composable
internal fun BotCommandRow(command: BotCommand, modifier: Modifier = Modifier, onSend: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ListItem(
        modifier = modifier
            .padding(bottom = CardGap)
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onSend),
        colors = ListItemDefaults.colors(containerColor = colors.surfaceContainerHigh),
        headlineContent = { Text(command.text, color = colors.primary) },
        supportingContent = if (command.description.isEmpty()) null else {
            { Text(command.description, color = colors.onSurfaceVariant) }
        },
    )
}
