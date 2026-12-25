package pw.komet.app.frontend.chats.create

import pw.komet.app.frontend.widgets.launchIfPossible
import androidx.compose.ui.text.style.TextAlign
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.data.chats.ChatCreationRepository
import pw.komet.app.data.contacts.ContactEntry
import pw.komet.app.data.media.AvatarImage
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * "New group", the original's `create_group_flow.dart`: one sheet with two steps — pick the
 * members from the address book, then the name and an optional picture. As in the original
 * there is no minimum: a group of one is allowed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateGroupSheet(onDismiss: () -> Unit, onCreated: (Long) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val contacts by account.contacts.addressBook.collectAsStateWithLifecycle()
    val selected = remember { mutableStateListOf<ContactEntry>() }
    var details by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var picture by remember { mutableStateOf<Uri?>(null) }
    var creating by remember { mutableStateOf(false) }
    val create = rememberChatCreation(ChatCreationRepository.Kind.Group, onCreated) { creating = it }
    LaunchedEffect(Unit) { account.contacts.ensureAddressBook() }

    CreationSheet(onDismiss) { _ ->
        AnimatedContent(
            targetState = details,
            transitionSpec = {
                val sign = if (targetState) 1 else -1
                (slideInHorizontally(tween(200)) { sign * it / 20 } + fadeIn(tween(200))) togetherWith
                    (slideOutHorizontally(tween(200)) { -sign * it / 20 } + fadeOut(tween(200)))
            },
            label = "createGroupStep",
        ) { onDetails ->
            if (!onDetails) {
                val visible = contacts.filter { it.id != account.accountId }
                    .filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
                Column(Modifier.fillMaxWidth()) {
                    SheetHeader(stringResource(R.string.create_group_select_participants), onClose = onDismiss)
                    if (selected.isNotEmpty()) {
                        SelectedChips(selected) { selected.remove(it) }
                    }
                    SearchRow(query) { query = it }
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp)) {
                        items(visible, key = { it.id }) { contact ->
                            MemberRow(contact, contact in selected) {
                                if (!selected.remove(contact)) selected.add(contact)
                            }
                        }
                    }
                    ButtonRow(
                        secondary = stringResource(R.string.create_group_cancel),
                        onSecondary = onDismiss,
                        primary = stringResource(R.string.create_group_next),
                        onPrimary = { details = true },
                    )
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    SheetHeader(
                        title = stringResource(R.string.create_group_title),
                        onBack = { details = false },
                        onClose = onDismiss,
                    )
                    TitleRow(
                        picture = picture,
                        avatarSize = 44.dp,
                        title = title,
                        hint = stringResource(R.string.create_group_name_hint),
                        autofocus = false,
                        onPicture = { picture = it },
                        onTitle = { title = it },
                    )
                    ButtonRow(
                        secondary = stringResource(R.string.create_group_cancel),
                        onSecondary = onDismiss,
                        primary = stringResource(if (creating) R.string.create_group_creating else R.string.create_group_create),
                        primaryEnabled = title.isNotBlank() && !creating,
                        onPrimary = { create(title, selected.map { it.id }, picture) },
                    )
                }
            }
        }
    }
}

/**
 * "Add member" in a group's profile, the original's `showAddMembersSheet`: the address book
 * without the people already in the chat, several at once, one CHAT_MEMBERS_UPDATE for all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMembersSheet(chatId: Long, existing: Set<Long>, onDismiss: () -> Unit, onAdded: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val contacts by account.contacts.addressBook.collectAsStateWithLifecycle()
    val selected = remember { mutableStateListOf<ContactEntry>() }
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val added = stringResource(R.string.chat_info_members_added)
    val failed = stringResource(R.string.chat_info_add_members_error)
    LaunchedEffect(Unit) { account.contacts.ensureAddressBook() }

    CreationSheet(onDismiss) { _ ->
        val candidates = contacts.filter { it.id != account.accountId && it.id !in existing }
        val visible = candidates.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        Column(Modifier.fillMaxWidth()) {
            SheetHeader(stringResource(R.string.chat_info_add_member), onClose = onDismiss)
            if (selected.isNotEmpty()) {
                SelectedChips(selected) { selected.remove(it) }
            }
            SearchRow(query) { query = it }
            if (candidates.isEmpty()) {
                Text(
                    text = stringResource(R.string.chat_info_add_members_empty),
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    textAlign = TextAlign.Center,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp)) {
                items(visible, key = { it.id }) { contact ->
                    MemberRow(contact, contact in selected) {
                        if (!selected.remove(contact)) selected.add(contact)
                    }
                }
            }
            ButtonRow(
                secondary = stringResource(R.string.create_group_cancel),
                onSecondary = onDismiss,
                primary = if (selected.isEmpty()) {
                    stringResource(R.string.chat_info_add_members_action)
                } else {
                    "${stringResource(R.string.chat_info_add_members_action)} · ${selected.size}"
                },
                primaryEnabled = selected.isNotEmpty() && !adding,
                onPrimary = {
                    adding = true
                    scope.launch {
                        val ok = account.chatAdmin.addMembers(chatId, selected.map { it.id })
                        adding = false
                        showNotification(if (ok) added else failed)
                        if (ok) onAdded()
                    }
                },
            )
        }
    }
}

/** "New channel", the original's `create_channel_flow.dart`: a name, a picture and a line on what a channel is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateChannelSheet(onDismiss: () -> Unit, onCreated: (Long) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var title by remember { mutableStateOf("") }
    var picture by remember { mutableStateOf<Uri?>(null) }
    var creating by remember { mutableStateOf(false) }
    val create = rememberChatCreation(ChatCreationRepository.Kind.Channel, onCreated) { creating = it }
    CreationSheet(onDismiss) { settled ->
        Column(Modifier.fillMaxWidth()) {
            SheetHeader(stringResource(R.string.chat_list_create_channel), onClose = onDismiss)
            TitleRow(
                picture = picture,
                avatarSize = 52.dp,
                title = title,
                hint = stringResource(R.string.channel_settings_name),
                autofocus = settled,
                onPicture = { picture = it },
                onTitle = { title = it },
            )
            Text(
                text = stringResource(R.string.create_channel_description),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
            )
            ButtonRow(
                secondary = stringResource(R.string.create_channel_cancel),
                onSecondary = onDismiss,
                primary = stringResource(if (creating) R.string.create_channel_creating else R.string.create_channel_create),
                primaryEnabled = title.isNotBlank() && !creating,
                onPrimary = { create(title, emptyList(), picture) },
            )
        }
    }
}

/**
 * The shared tail of both flows: create, hand the new chat over at once, then put the
 * picture up — its failure is reported but never undoes the chat.
 */
@Composable
private fun rememberChatCreation(
    kind: ChatCreationRepository.Kind,
    onCreated: (Long) -> Unit,
    onBusy: (Boolean) -> Unit,
): (String, List<Long>, Uri?) -> Unit {
    val account = LocalAccountSession.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val group = kind == ChatCreationRepository.Kind.Group
    val failed = stringResource(if (group) R.string.create_group_failed else R.string.create_channel_failed)
    val processFailed = stringResource(
        if (group) R.string.create_group_avatar_process_failed else R.string.create_channel_avatar_process_failed,
    )
    val uploadFailed = stringResource(
        if (group) R.string.create_group_avatar_upload_failed else R.string.create_channel_avatar_upload_failed,
    )
    val tooLarge = stringResource(R.string.group_settings_photo_too_large)
    return { title, members, picture ->
        onBusy(true)
        scope.launch {
            val chatId = account.chatCreation.create(kind, title, members)
            onBusy(false)
            if (chatId == null) {
                showNotification(failed)
                return@launch
            }
            onCreated(chatId)
            if (picture != null) {
                account.scope.launch {
                    when (val prepared = withContext(Dispatchers.IO) { AvatarImage.prepare(context, picture) }) {
                        is AvatarImage.Result.Ready ->
                            if (account.chatCreation.setPhoto(chatId, prepared.file) is ChatCreationRepository.PhotoResult.Failed) {
                                showNotification(uploadFailed)
                            }
                        AvatarImage.Result.TooLarge -> showNotification(tooLarge)
                        AvatarImage.Result.Failed -> showNotification(processFailed)
                    }
                }
            }
        }
    }
}

/**
 * [content] is told when the sheet has finished rising: a field focused earlier brings the
 * keyboard up while the sheet is still on its way, and the keyboard arrives first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreationSheet(onDismiss: () -> Unit, content: @Composable (settled: Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.85f
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(sheetState) {
        snapshotFlow { sheetState.currentValue == SheetValue.Expanded && sheetState.targetValue == SheetValue.Expanded }
            .first { it }
        settled = true
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(max = maxHeight).padding(bottom = 12.dp)) { content(settled) }
    }
}

@Composable
private fun SheetHeader(title: String, onClose: () -> Unit, onBack: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = if (onBack == null) 16.dp else 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { SymbolIcon(Symbols.arrow_back, color = cs.onSurface) }
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            color = cs.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.W600,
        )
        IconButton(onClick = onClose) { SymbolIcon(Symbols.close, color = cs.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedChips(selected: List<ContactEntry>, onRemove: (ContactEntry) -> Unit) {
    val cs = MaterialTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        selected.forEach { contact ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(cs.surfaceContainerHighest)
                    .clickable { onRemove(contact) }
                    .padding(start = 4.dp, top = 4.dp, end = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ContactAvatar(name = contact.name, size = 24.dp, avatarUrl = contact.avatarUrl)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = contact.name,
                    modifier = Modifier.widthIn(max = 140.dp),
                    color = cs.onSurface,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SearchRow(query: String, onQuery: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(Symbols.search, color = cs.onSurfaceVariant, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.members_search_hint), color = cs.onSurfaceVariant, fontSize = 14.sp)
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = cs.onSurface, fontSize = 14.sp),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun MemberRow(contact: ContactEntry, selected: Boolean, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(name = contact.name, size = 40.dp, avatarUrl = contact.avatarUrl)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                contact.name,
                color = cs.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.W500,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.contact_profile_recently_active),
                color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                fontSize = 12.sp,
            )
        }
        if (selected) {
            Box(
                Modifier.size(22.dp).background(cs.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.check, color = cs.onPrimary, size = 16.dp)
            }
        }
    }
}

@Composable
private fun TitleRow(
    picture: Uri?,
    avatarSize: Dp,
    title: String,
    hint: String,
    autofocus: Boolean,
    onPicture: (Uri) -> Unit,
    onTitle: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val showNotification = LocalShowNotification.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPicture(uri)
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(autofocus) { if (autofocus) runCatching { focus.requestFocus() } }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(avatarSize)
                .clip(CircleShape)
                .background(cs.surfaceContainerHighest)
                .clickable {
                    if (!pick.launchIfPossible(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))) {
                        showNotification(context.getString(R.string.no_app_for_action))
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (picture != null) {
                AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(avatarSize))
            } else {
                SymbolIcon(Symbols.add_a_photo, color = cs.onSurfaceVariant, size = if (avatarSize > 48.dp) 22.dp else 20.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (title.isEmpty()) Text(hint, color = cs.onSurfaceVariant, fontSize = 16.sp)
            BasicTextField(
                value = title,
                onValueChange = onTitle,
                singleLine = true,
                textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
    }
}

@Composable
private fun ButtonRow(
    secondary: String,
    onSecondary: () -> Unit,
    primary: String,
    onPrimary: () -> Unit,
    primaryEnabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PillButton(secondary, filled = false, enabled = true, onTap = onSecondary, modifier = Modifier.weight(1f))
        PillButton(primary, filled = true, enabled = primaryEnabled, onTap = onPrimary, modifier = Modifier.weight(1f))
    }
}

/** The original's `_PillButton`: 44 dp, fully round; the filled one fades to 40 % when disabled. */
@Composable
internal fun PillButton(label: String, filled: Boolean, enabled: Boolean, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val background = when {
        !filled -> cs.surfaceContainerHighest
        enabled -> cs.primary
        else -> cs.primary.copy(alpha = 0.4f)
    }
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(background)
            .clickable(enabled = enabled, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (filled) cs.onPrimary else cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.W600)
    }
}
