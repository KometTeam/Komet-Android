package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pw.komet.app.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import pw.komet.app.backend.Api
import pw.komet.app.backend.Opcode
import pw.komet.app.backend.protocol.ServerPush
import pw.komet.app.backend.protocol.longValue
import pw.komet.app.backend.protocol.ContentMessagePayload
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.formatDateTimeWords
import pw.komet.app.ui.theme.UnboundedFontFamily

/** One message waiting on the server, as the list shows it. */
private data class ScheduledEntry(
    val id: String,
    val text: String,
    val attachLabel: String?,
    val fireAt: Long,
)

/**
 * The queue the server holds for this chat. It is fetched, never cached: the messages may
 * fire, or be moved from another device, while the screen is open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduledMessagesScreen(chatId: Long, chatName: String, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val editFailed = stringResource(R.string.scheduled_edit_failed)
    val deleteFailed = stringResource(R.string.scheduled_delete_failed)
    val pickTitle = stringResource(R.string.scheduled_pick_time_title)
    val genericAttach = stringResource(R.string.scheduled_attach_generic)

    var entries by remember { mutableStateOf<List<ScheduledEntry>?>(null) }
    var editing by remember { mutableStateOf<ScheduledEntry?>(null) }
    val authorized by Api.authorized.collectAsStateWithLifecycle()

    suspend fun reload() {
        entries = account.scheduled.list(chatId).map { it.toEntry(genericAttach) }
    }

    /** A reconnect and a NOTIF_MSG_DELAYED both mean the queue may have moved on. */
    LaunchedEffect(chatId, authorized) {
        if (authorized) reload()
    }
    LaunchedEffect(chatId) {
        Api.pushes
            .filter { it.rawOpcode == Opcode.NOTIF_MSG_DELAYED.wireValue }
            .filterIsInstance<ServerPush.Unsupported>()
            .filter { it.payload["chatId"].longValue() == chatId }
            .collect { reload() }
    }

    Column(Modifier.fillMaxSize().background(cs.surface)) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(cs.surfaceContainerHigh)
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.arrow_back, color = cs.onSurface, size = 24.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.scheduled_app_bar_title),
                    color = cs.onSurface,
                    fontSize = 16.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.W600,
                    fontFamily = UnboundedFontFamily,
                )
                Text(
                    text = chatName,
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val list = entries
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = cs.onSurfaceVariant, strokeWidth = 3.dp)
            }
            list.isEmpty() -> EmptyQueue()
            else -> LazyColumn(contentPadding = PaddingValues(16.dp)) {
                items(list, key = { it.id }) { entry ->
                    ScheduledTile(
                        entry = entry,
                        onEdit = { editing = entry },
                        onDelete = {
                            scope.launch {
                                if (account.scheduled.cancel(chatId, entry.id)) {
                                    entries = list.filterNot { it.id == entry.id }
                                } else {
                                    showNotification(deleteFailed)
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }

    editing?.let { entry ->
        ModalBottomSheet(
            onDismissRequest = { editing = null },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            SchedulePickerSheet(
                title = pickTitle,
                initialMillis = entry.fireAt,
                onPick = { millis ->
                    editing = null
                    scope.launch {
                        val moved = account.scheduled.reschedule(
                            chatId = chatId,
                            messageId = entry.id,
                            text = entry.text,
                            timeToFire = millis,
                        )
                        if (moved) reload() else showNotification(editFailed)
                    }
                },
            )
        }
    }
}

@Composable
private fun EmptyQueue() {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SymbolIcon(Symbols.schedule, color = cs.onSurfaceVariant, size = 56.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.scheduled_empty),
            color = cs.onSurfaceVariant,
            fontSize = 15.sp,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun ScheduledTile(entry: ScheduledEntry, onEdit: () -> Unit, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(cs.surfaceContainerHigh)
            .clickable(onClick = onEdit)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            if (entry.text.isNotEmpty()) {
                Text(
                    text = entry.text,
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                )
            } else {
                Text(
                    text = entry.attachLabel.orEmpty(),
                    color = cs.onSurfaceVariant,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    fontStyle = FontStyle.Italic,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymbolIcon(Symbols.schedule, color = cs.primary, size = 14.dp, weight = 500)
                Spacer(Modifier.width(4.dp))
                Text(
                    text = formatDateTimeWords(entry.fireAt),
                    color = cs.primary,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.W500,
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            SymbolIcon(Symbols.delete, color = cs.error, size = 22.dp)
        }
    }
}

private fun ContentMessagePayload.toEntry(genericAttach: String) = ScheduledEntry(
    id = resolvedId.orEmpty(),
    text = text.orEmpty(),
    attachLabel = genericAttach,
    fireAt = resolvedTimeToFire ?: resolvedTime,
)
