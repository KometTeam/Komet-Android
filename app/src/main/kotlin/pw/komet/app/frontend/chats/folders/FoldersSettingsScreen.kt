package pw.komet.app.frontend.chats.folders

import pw.komet.app.frontend.widgets.Haptics
import androidx.compose.ui.platform.LocalView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.data.chats.FolderDraft
import pw.komet.app.data.chats.FolderFilter
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

private enum class Preset(val title: Int, val filters: Set<Int>) {
    Unread(R.string.folders_settings_preset_unread, setOf(FolderFilter.UNREAD)),
    Personal(R.string.folders_settings_preset_personal, setOf(FolderFilter.CONTACT, FolderFilter.NOT_CONTACT)),
}

/**
 * Port of `folders_settings_section.dart`: "All chats" on top, the folders in the order the
 * tabs show them — dragged by their handle into a new one, sent with FOLDERS_REORDER — each
 * opening its editor, with delete under ⋮; "Create folder" below, and the recommended
 * folders the account does not have yet. Not ported: the channels preset, which the server
 * offers only after its own suggestion flag. Shown as the second tab of the chat settings.
 */
@Composable
fun FoldersSettingsContent() {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val folders by account.chats.folders.collectAsStateWithLifecycle()
    val rows = remember { mutableStateListOf<ChatFolderPayload>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(folders) {
        if (dragging == null) {
            rows.clear()
            rows.addAll(account.folders.editable())
        }
    }
    var editing by remember { mutableStateOf<FolderDraft?>(null) }
    var deleting by remember { mutableStateOf<ChatFolderPayload?>(null) }
    val adding = remember { mutableStateListOf<Preset>() }
    val reorderFailed = stringResource(R.string.folders_settings_reorder_failed)
    val addFailed = stringResource(R.string.folders_settings_add_failed)
    val deleteFailed = stringResource(R.string.folder_edit_delete_failed)
    val presetTitles = Preset.entries.associateWith { stringResource(it.title) }
    val presets = Preset.entries.filter { preset ->
        rows.none { folder -> folder.filters.mapNotNull { it.toString().toIntOrNull() }.toSet() == preset.filters }
    }

    fun reorder() {
        val order = rows.map { it.resolvedId }
        scope.launch {
            if (account.folders.reorder(order) != null) {
                showNotification(reorderFailed)
                rows.clear()
                rows.addAll(account.folders.editable())
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState(), enabled = dragging == null)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
    ) {
        SettingsCard {
            FolderRow(
                leading = { SymbolIcon(Symbols.sms, color = cs.onSurface, size = 24.dp) },
                title = stringResource(R.string.chat_list_all_chats_folder),
            )
            ReorderableColumn(
                items = rows,
                key = { it.resolvedId },
                onDragging = { dragging = it },
                onDropped = ::reorder,
            ) { folder, handle ->
                val canDelete = account.folders.draftOf(folder).canDelete
                FolderRow(
                    leading = { Box(handle) { SymbolIcon(Symbols.menu, color = cs.onSurfaceVariant, size = 24.dp) } },
                    title = folder.title.orEmpty().trim(),
                    onTap = { editing = account.folders.draftOf(folder) },
                    trailing = if (canDelete) {
                        { FolderMenu(onDelete = { deleting = folder }) }
                    } else {
                        null
                    },
                )
            }
            FolderRow(
                leading = { SymbolIcon(Symbols.add, color = cs.primary, size = 24.dp) },
                title = stringResource(R.string.folders_settings_create),
                titleColor = cs.primary,
                onTap = { editing = FolderDraft.empty() },
            )
        }
        if (presets.isNotEmpty()) {
            Text(
                text = stringResource(R.string.folders_settings_recommended).uppercase(),
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 8.dp),
                color = cs.primary.copy(alpha = 0.72f),
                fontSize = 13.sp,
                fontWeight = FontWeight.W600,
                letterSpacing = 0.8.sp,
            )
            SettingsCard {
                presets.forEach { preset ->
                    FolderRow(
                        leading = { SymbolIcon(Symbols.folder, color = cs.onSurfaceVariant, size = 24.dp) },
                        title = presetTitles.getValue(preset),
                        trailing = {
                            IconButton(
                                onClick = {
                                    if (preset in adding) return@IconButton
                                    adding += preset
                                    scope.launch {
                                        val draft = FolderDraft.empty().copy(
                                            title = presetTitles.getValue(preset),
                                            types = preset.filters - FolderFilter.UNREAD,
                                            onlyUnread = FolderFilter.UNREAD in preset.filters,
                                        )
                                        if (account.folders.save(draft) != null) showNotification(addFailed)
                                        adding -= preset
                                    }
                                },
                            ) {
                                if (preset in adding) {
                                    CircularProgressIndicator(Modifier.size(20.dp), color = cs.primary, strokeWidth = 2.dp)
                                } else {
                                    SymbolIcon(Symbols.add, color = cs.primary, size = 22.dp)
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    editing?.let { draft ->
        FolderEditSheet(initial = draft, onDismiss = { editing = null })
    }
    deleting?.let { folder ->
        ConfirmCard(
            title = stringResource(R.string.folder_edit_delete_folder),
            message = stringResource(R.string.folder_action_delete_confirm, folder.title.orEmpty().trim()),
            confirmLabel = stringResource(R.string.msg_actions_delete),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                deleting = null
                scope.launch { if (account.folders.delete(folder.resolvedId) != null) showNotification(deleteFailed) }
            },
            onDismiss = { deleting = null },
        )
    }
}

/**
 * Rows dragged by a handle into a new order: the row follows the finger over the others, and
 * passes one as soon as it is past half of it — Flutter's `ReorderableListView`, which the
 * original uses, does the same. [onDropped] is told once the finger lifts.
 */
@Composable
private fun <T> ReorderableColumn(
    items: MutableList<T>,
    key: (T) -> String,
    onDragging: (String?) -> Unit,
    onDropped: () -> Unit,
    row: @Composable (item: T, handle: Modifier) -> Unit,
) {
    val haptics = LocalView.current
    var draggedKey by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(1) }
    Column {
        items.forEach { item ->
            val itemKey = key(item)
            key(itemKey) {
                val lifted = itemKey == draggedKey
                val elevation by animateFloatAsState(if (lifted) 1f else 0f, label = "lift")
                Box(
                    Modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .onSizeChanged { rowHeight = it.height.coerceAtLeast(1) }
                        .graphicsLayer { translationY = if (lifted) offset else 0f }
                        .shadow((6 * elevation).dp, RoundedCornerShape(16.dp), clip = false)
                        .background(
                            if (elevation > 0f) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
                            RoundedCornerShape(16.dp),
                        ),
                ) {
                    val handle = Modifier.pointerInput(itemKey) {
                        detectDragGestures(
                            onDragStart = {
                                draggedKey = itemKey
                                offset = 0f
                                onDragging(itemKey)
                                Haptics.longPress(haptics)
                            },
                            onDragEnd = {
                                draggedKey = null
                                offset = 0f
                                onDragging(null)
                                onDropped()
                            },
                            onDragCancel = {
                                draggedKey = null
                                offset = 0f
                                onDragging(null)
                                onDropped()
                            },
                        ) { change, drag ->
                            change.consume()
                            offset += drag.y
                            val index = items.indexOfFirst { key(it) == itemKey }
                            if (offset > rowHeight / 2f && index < items.lastIndex) {
                                items.add(index + 1, items.removeAt(index))
                                offset -= rowHeight
                            } else if (offset < -rowHeight / 2f && index > 0) {
                                items.add(index - 1, items.removeAt(index))
                                offset += rowHeight
                            }
                        }
                    }
                    row(item, handle)
                }
            }
        }
    }
}

@Composable
private fun FolderRow(
    leading: @Composable () -> Unit,
    title: String,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    trailing: (@Composable () -> Unit)? = null,
    onTap: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .let { if (onTap != null) it.clickable(onClick = onTap) else it }
            .padding(start = 20.dp, end = if (trailing == null) 20.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(18.dp))
        Text(
            text = title,
            color = titleColor,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
private fun FolderMenu(onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box {
        var open by remember { mutableStateOf(false) }
        IconButton(onClick = { open = true }) { SymbolIcon(Symbols.more_vert, color = cs.onSurfaceVariant) }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp),
        ) {
            DropdownMenuItem(
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SymbolIcon(Symbols.delete, color = cs.error, size = 20.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.msg_actions_delete), color = cs.error)
                    }
                },
                onClick = {
                    open = false
                    onDelete()
                },
            )
        }
    }
}
