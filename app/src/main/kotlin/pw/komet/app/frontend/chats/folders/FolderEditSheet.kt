package pw.komet.app.frontend.chats.folders

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.ApiError
import pw.komet.app.backend.text
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.data.chats.FolderDraft
import pw.komet.app.data.chats.FolderFilter
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.create.PillButton
import pw.komet.app.frontend.chats.displayName
import pw.komet.app.frontend.chats.fallbackTitleResource
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * Port of `folder_edit_sheet.dart`: the name, chat types and single chats in one searchable
 * list, the "show only" switches, and delete (or clear) beside create/save. Filters the editor
 * does not know are kept as the folder had them, and a folder whose options forbid an edit
 * shows that part read-only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderEditSheet(initial: FolderDraft, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val chats by account.chats.chats.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    val isNew = initial.id == null
    val saveFailed = stringResource(R.string.folder_edit_save_failed)
    val deleteFailed = stringResource(R.string.folder_edit_delete_failed)
    val typeLabels = FolderFilter.types.associateWith { stringResource(typeLabel(it)) }
    val needle = query.trim()
    val types = FolderFilter.types.filter { needle.isEmpty() || typeLabels.getValue(it).contains(needle, ignoreCase = true) }
    val visibleChats = remember(chats, needle, context, LocalConfiguration.current) {
        if (needle.isEmpty()) chats else chats.filter { chat ->
            val name = chat.title ?: context.getString(chat.fallbackTitleResource)
            name.contains(needle, ignoreCase = true)
        }
    }

    fun save() {
        if (busy || !draft.canSave) return
        busy = true
        scope.launch {
            val error = account.folders.save(draft)
            busy = false
            when (error) {
                null -> onDismiss()
                is ApiError.Server -> showNotification(error.text(context))
                else -> showNotification(saveFailed)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).imePadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(if (isNew) R.string.folder_edit_new_title else R.string.folder_edit_edit_title),
                    modifier = Modifier.weight(1f),
                    color = cs.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.W600,
                    fontFamily = UnboundedFontFamily,
                )
                IconButton(onClick = { if (!busy) onDismiss() }) {
                    SymbolIcon(Symbols.close, color = cs.onSurfaceVariant)
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            ) {
                item(key = "title") {
                    Card {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                if (draft.title.isEmpty()) {
                                    Text(stringResource(R.string.folder_edit_name_hint), color = cs.onSurfaceVariant, fontSize = 16.sp)
                                }
                                BasicTextField(
                                    value = draft.title,
                                    onValueChange = { draft = draft.copy(title = it.take(FolderDraft.TITLE_LIMIT)) },
                                    enabled = draft.canEditTitle && !busy,
                                    singleLine = true,
                                    textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
                                    cursorBrush = SolidColor(cs.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Text("${draft.title.length}/${FolderDraft.TITLE_LIMIT}", color = cs.onSurfaceVariant, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                item(key = "search") {
                    CardTop {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            SymbolIcon(Symbols.search, color = cs.onSurfaceVariant, size = 20.dp)
                            Spacer(Modifier.width(12.dp))
                            Box(Modifier.weight(1f)) {
                                if (query.isEmpty()) {
                                    Text(stringResource(R.string.members_search_hint), color = cs.onSurfaceVariant, fontSize = 14.sp)
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = cs.onSurface, fontSize = 14.sp),
                                    cursorBrush = SolidColor(cs.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
                if (types.isNotEmpty() && draft.canEditFilters) {
                    item(key = "types_label") { CardMiddle { SectionLabel(stringResource(R.string.folder_edit_chat_types_section)) } }
                    items(types, key = { "type:$it" }) { type ->
                        CardMiddle {
                            PickRow(
                                leading = {
                                    Box(
                                        Modifier.size(40.dp).background(cs.surfaceContainerHigh, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) { SymbolIcon(typeIcon(type), color = cs.onSurface, size = 20.dp) }
                                },
                                title = typeLabels.getValue(type),
                                subtitle = null,
                                selected = type in draft.types,
                                enabled = !busy,
                            ) {
                                draft = draft.copy(types = if (type in draft.types) draft.types - type else draft.types + type)
                            }
                        }
                    }
                }
                if (visibleChats.isNotEmpty()) {
                    item(key = "chats_label") { CardMiddle { SectionLabel(stringResource(R.string.folder_edit_chats_section)) } }
                    items(visibleChats, key = { "chat:${it.id}" }) { chat ->
                        CardMiddle {
                            ChatPickRow(chat, chat.displayName(), chat.id in draft.chatIds, !busy) {
                                draft = draft.copy(
                                    chatIds = if (chat.id in draft.chatIds) draft.chatIds - chat.id else draft.chatIds + chat.id,
                                )
                            }
                        }
                    }
                }
                if (types.isEmpty() && visibleChats.isEmpty()) {
                    item(key = "empty") {
                        CardMiddle {
                            Text(
                                stringResource(R.string.contacts_search_empty),
                                color = cs.onSurfaceVariant,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp),
                            )
                        }
                    }
                }
                item(key = "picker_end") { CardBottom { Spacer(Modifier.height(8.dp)) } }
                if (draft.canEditFilters) {
                    item(key = "show_only") {
                        Spacer(Modifier.height(12.dp))
                        SectionLabel(stringResource(R.string.folder_edit_show_only_section))
                        Card {
                            Column {
                                ToggleRow(Symbols.notifications, stringResource(R.string.folder_edit_not_muted_chats), draft.onlyNotMuted, !busy) {
                                    draft = draft.copy(onlyNotMuted = it)
                                }
                                ToggleRow(Symbols.mark_chat_unread, stringResource(R.string.folder_edit_unread_chats), draft.onlyUnread, !busy) {
                                    draft = draft.copy(onlyUnread = it)
                                }
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isNew) {
                    val hasSelection = draft.types.isNotEmpty() || draft.chatIds.isNotEmpty() || draft.onlyUnread || draft.onlyNotMuted
                    PillButton(
                        label = stringResource(R.string.folder_edit_clear_selection),
                        filled = false,
                        enabled = hasSelection && !busy,
                        onTap = { draft = draft.copy(types = emptySet(), chatIds = emptySet(), onlyUnread = false, onlyNotMuted = false) },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    PillButton(
                        label = stringResource(R.string.folder_edit_delete_folder),
                        filled = false,
                        enabled = draft.canDelete && !busy,
                        onTap = { confirmingDelete = true },
                        modifier = Modifier.weight(1f),
                    )
                }
                PillButton(
                    label = stringResource(if (isNew) R.string.folder_edit_create else R.string.edit_profile_save),
                    filled = true,
                    enabled = draft.canSave && !busy,
                    onTap = ::save,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (confirmingDelete) {
        ConfirmCard(
            title = stringResource(R.string.folder_edit_delete_folder),
            message = stringResource(R.string.folder_edit_delete_confirm, initial.title),
            confirmLabel = stringResource(R.string.msg_actions_delete),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                confirmingDelete = false
                val id = initial.id ?: return@ConfirmCard
                busy = true
                scope.launch {
                    val error = account.folders.delete(id)
                    busy = false
                    if (error == null) onDismiss() else showNotification(deleteFailed)
                }
            },
            onDismiss = { confirmingDelete = false },
        )
    }
}

private fun typeLabel(type: Int): Int = when (type) {
    FolderFilter.CONTACT -> R.string.folder_edit_type_contacts
    FolderFilter.NOT_CONTACT -> R.string.folder_edit_type_non_contacts
    FolderFilter.CHAT -> R.string.auth_limits_signup_groups_title
    FolderFilter.CHANNEL -> R.string.folder_edit_type_channels
    else -> R.string.folder_edit_type_bots
}

private fun typeIcon(type: Int): Int = when (type) {
    FolderFilter.CONTACT -> Symbols.person
    FolderFilter.NOT_CONTACT -> Symbols.person_off
    FolderFilter.CHAT -> Symbols.group
    FolderFilter.CHANNEL -> Symbols.campaign
    else -> Symbols.smart_toy
}

private val CardRadius = 20.dp

@Composable
private fun Card(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(CardRadius)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) { content() }
}

/** The picker card is many list items; each draws its own slice of the one rounded card. */
@Composable
private fun CardTop(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = CardRadius, topEnd = CardRadius))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) { content() }
}

@Composable
private fun CardMiddle(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest)) { content() }
}

@Composable
private fun CardBottom(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = CardRadius, bottomEnd = CardRadius))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) { content() }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 11.sp,
        fontWeight = FontWeight.W600,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun ChatPickRow(chat: ChatPreview, name: String, selected: Boolean, enabled: Boolean, onTap: () -> Unit) {
    PickRow(
        leading = { ContactAvatar(name, size = 40.dp, avatarUrl = chat.avatarUrl, savedMessages = chat.isSavedMessages) },
        title = name,
        subtitle = if (chat.isSavedMessages) stringResource(R.string.folder_edit_saved_messages_subtitle) else null,
        selected = selected,
        enabled = enabled,
        onTap = onTap,
    )
}

@Composable
private fun PickRow(
    leading: @Composable () -> Unit,
    title: String,
    subtitle: String?,
    selected: Boolean,
    enabled: Boolean,
    onTap: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val mark by animateFloatAsState(if (selected) 1f else 0f, tween(150), label = "pick")
    Row(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onTap).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.W500, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, color = cs.onSurfaceVariant.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1)
            }
        }
        Box(
            Modifier
                .size(22.dp)
                .graphicsLayer {
                    scaleX = mark
                    scaleY = mark
                }
                .background(cs.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) { SymbolIcon(Symbols.check, color = cs.onPrimary, size = 16.dp) }
    }
}

@Composable
private fun ToggleRow(icon: Int, title: String, value: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SymbolIcon(icon, color = cs.onSurfaceVariant, size = 22.dp)
        Spacer(Modifier.width(16.dp))
        Text(title, color = cs.onSurface, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange, enabled = enabled)
    }
}
