package pw.komet.app.frontend.contacts

import pw.komet.app.frontend.calls.call.CallBar
import pw.komet.app.frontend.chats.chat.formatLastSeen
import pw.komet.app.data.contacts.ContactPresence
import androidx.activity.compose.BackHandler
import pw.komet.app.frontend.widgets.SavedMessagesAvatar
import pw.komet.app.ui.theme.AvatarFill
import pw.komet.app.frontend.widgets.avatarFill
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import pw.komet.app.data.contacts.ContactSearch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import pw.komet.app.R
import pw.komet.app.data.contacts.ContactEntry
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.info.ChatInfoScreen
import pw.komet.app.frontend.widgets.EmptyState
import pw.komet.app.frontend.widgets.LoadingState
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.LocalScreenHidden
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
fun ContactsScreen(bottomContentPadding: Dp, onBack: (() -> Unit)? = null, active: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val navigator = LocalScreenNavigator.current
    val viewModel = viewModel { ContactsViewModel(account) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val presenceRevision by account.contacts.presenceRevision.collectAsStateWithLifecycle()

    fun openProfile(contact: ContactEntry) {
        val target = navigator ?: return
        account.chats.rememberDialog(contact.id, contact.name, contact.avatarUrl)
        val chatId = contact.id xor account.accountId
        target.pushProfile("ChatInfo") { ChatInfoScreen(chatId = chatId, onBack = { target.pop() }) }
    }

    var adding by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun stopSearch() {
        query = ""
        searching = false
        keyboard?.hide()
    }
    /**
     * Only while this screen is the one in front: composed after the navigator's own handler, it
     * otherwise kept Back from a profile opened over it and from the other tabs.
     */
    val hidden by LocalScreenHidden.current
    BackHandler(enabled = searching && active && !hidden, onBack = ::stopSearch)
    var deleting by remember { mutableStateOf<ContactEntry?>(null) }
    val scope = rememberCoroutineScope()
    val deleted = stringResource(R.string.contact_deleted)
    val deleteFailed = stringResource(R.string.contact_delete_failed)
    if (adding) {
        AddContactCard(
            onDismiss = { adding = false },
            onAdded = { added ->
                adding = false
                openProfile(ContactEntry(id = added.id, name = added.name, phone = "", avatarUrl = added.avatarUrl))
            },
        )
    }
    deleting?.let { contact ->
        DeleteContactConfirm(
            onConfirm = {
                deleting = null
                scope.launch {
                    showNotification(if (account.contacts.remove(contact.id)) deleted else deleteFailed)
                }
            },
            onDismiss = { deleting = null },
        )
    }

    Column(Modifier.fillMaxSize().background(cs.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (onBack != null) 8.dp else 20.dp, top = 16.dp, end = 12.dp, bottom = 12.dp)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (searching) {
                LaunchedEffect(Unit) { searchFocus.requestFocus() }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = cs.onSurface, fontSize = 18.sp),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.weight(1f).focusRequester(searchFocus),
                    decorationBox = { field ->
                        Box {
                            if (query.isEmpty()) {
                                Text(stringResource(R.string.contacts_search_hint), color = cs.onSurfaceVariant, fontSize = 18.sp)
                            }
                            field()
                        }
                    },
                )
                HeaderIconButton(Symbols.close, ::stopSearch)
            } else {
                if (onBack != null) {
                    HeaderIconButton(Symbols.arrow_back, onBack)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = stringResource(R.string.contacts_title),
                    modifier = Modifier.weight(1f),
                    color = cs.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.W700,
                    fontFamily = UnboundedFontFamily,
                )
                HeaderIconButton(Symbols.person_add) { adding = true }
                HeaderIconButton(Symbols.search) { searching = true }
            }
        }

        val visible = remember(state.contacts, query, searching) {
            if (searching) ContactSearch.filter(state.contacts, query) else state.contacts
        }
        CallBar()
        when {
            state.loading -> LoadingState(Modifier.fillMaxSize())
            state.contacts.isEmpty() -> EmptyState(
                text = stringResource(R.string.attach_sheet_no_contacts),
                modifier = Modifier.fillMaxSize(),
            )
            visible.isEmpty() -> EmptyState(
                text = stringResource(R.string.contacts_search_empty),
                modifier = Modifier.fillMaxSize(),
            )
            else -> LazyColumn(contentPadding = PaddingValues(bottom = bottomContentPadding)) {
                items(visible, key = { it.id }) { contact ->
                    val presence = remember(contact.id, presenceRevision) { account.contacts.presenceOf(contact.id) }
                    ContactItem(contact, presence, onDelete = { deleting = contact }) { openProfile(contact) }
                }
            }
        }
    }
}

@Composable
private fun ContactItem(contact: ContactEntry, presence: ContactPresence?, onDelete: () -> Unit, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(start = 20.dp, top = 12.dp, end = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(contact.name, avatarUrl = contact.avatarUrl)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = contact.name,
                    color = cs.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.W600,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (contact.isVerified) {
                    Spacer(Modifier.width(4.dp))
                    SymbolIcon(Symbols.verified, color = cs.primary, size = 16.dp, fill = true, weight = 600)
                }
            }
            val status = contactStatus(contact, presence)
            if (status.isNotEmpty()) Spacer(Modifier.height(4.dp))
            if (status.isNotEmpty()) Text(
                text = status,
                color = cs.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            androidx.compose.material3.IconButton(onClick = { menu = true }) {
                SymbolIcon(Symbols.more_vert, color = cs.onSurfaceVariant, size = 20.dp)
            }
            androidx.compose.material3.DropdownMenu(
                expanded = menu,
                onDismissRequest = { menu = false },
                containerColor = cs.surfaceContainerHigh,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            ) {
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SymbolIcon(Symbols.delete, color = cs.error, size = 20.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.edit_contact_delete), color = cs.error, fontSize = 14.sp, fontWeight = FontWeight.W500)
                        }
                    },
                    onClick = {
                        menu = false
                        onDelete()
                    },
                )
            }
        }
    }
}

/**
 * The line under a contact's name: online, or when they were last seen, as the chat's header says
 * it, else their number. Deviation: the original writes "recently active" for anyone whose contact
 * record has an `updateTime` — every contact — which said nothing.
 */
@Composable
private fun contactStatus(contact: ContactEntry, presence: ContactPresence?): String = when {
    presence?.status == 1 -> stringResource(R.string.devices_online_status)
    presence?.status == 2 || presence?.status == 3 -> stringResource(R.string.contact_profile_recently_active)
    (presence?.seen ?: 0L) > 0L -> formatLastSeen(presence!!.seen)
    else -> contact.phone
}

@Composable
internal fun ContactAvatar(
    name: String,
    size: Dp = 48.dp,
    avatarUrl: String? = null,
    modifier: Modifier = Modifier,
    savedMessages: Boolean = false,
) {
    if (savedMessages) return SavedMessagesAvatar(size, modifier)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .avatarFill(name),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.firstOrNull()?.uppercase() ?: "?",
            color = AvatarFill.Letter,
            fontWeight = FontWeight.W600,
            fontSize = (size.value * 0.42f).sp,
        )
        if (!avatarUrl.isNullOrEmpty()) {
            AsyncImage(
                model = avatarUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun HeaderIconButton(codepoint: Int, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(Color.Transparent, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(codepoint = codepoint, color = cs.onSurface, size = 24.dp)
    }
}
