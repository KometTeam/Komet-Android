package pw.komet.app.frontend.chats.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.res.stringResource
import pw.komet.app.R
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.data.contacts.ContactEntry
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.chats.displayName
import pw.komet.app.frontend.chats.label
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalScreenTransitionProgress
import pw.komet.app.frontend.widgets.ScreenNavigator
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

fun ScreenNavigator.openSearchFromButton(boundsInRoot: () -> Rect?) {
    pushFromButton("Search", boundsInRoot) {
        val keyboard = LocalSoftwareKeyboardController.current
        SearchScreen(fieldAtBottom = true, onBack = {
            keyboard?.hide()
            pop()
        })
    }
}

@Composable
fun SearchScreen(fieldAtBottom: Boolean = false, onBack: () -> Unit) {
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val service = remember(account) { SearchService(account) }
    val focusRequester = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf(SearchResults.Empty) }

    val entrance = LocalScreenTransitionProgress.current
    LaunchedEffect(fieldAtBottom) {
        if (fieldAtBottom) snapshotFlow { entrance.value }.first { it >= 1f }
        focusRequester.requestFocus()
    }

    LaunchedEffect(query) {
        loading = false
        if (query.isBlank()) {
            results = SearchResults.Empty
            return@LaunchedEffect
        }
        delay(300)
        loading = true
        try {
            results = service.search(query)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            results = SearchResults.Empty
        } finally {
            loading = false
        }
    }

    val keyboard = LocalSoftwareKeyboardController.current

    fun openChat(chatId: Long) {
        val target = navigator ?: return
        keyboard?.hide()
        target.push("Chat") { ChatScreen(chatId = chatId, onBack = { target.pop() }) }
    }

    fun openContact(id: Long, name: String, avatarUrl: String?) {
        account.chats.rememberDialog(id, name, avatarUrl)
        openChat(id xor account.accountId)
    }

    SearchLayout(fieldAtBottom, input = { SearchInput(query, { query = it }, focusRequester, onBack) }) {
        SearchBody(
            query = query.trim(),
            loading = loading,
            results = results,
            onChat = ::openChat,
            onContact = ::openContact,
        )
    }
}

@Composable
private fun SearchLayout(fieldAtBottom: Boolean, input: @Composable () -> Unit, results: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val insets = if (fieldAtBottom) Modifier.safeDrawingPadding() else Modifier.statusBarsPadding().navigationBarsPadding()
    Column(Modifier.fillMaxSize().background(cs.surface).then(insets)) {
        if (!fieldAtBottom) input()
        Box(Modifier.fillMaxWidth().weight(1f)) { results() }
        if (fieldAtBottom) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = cs.surfaceContainerHigh,
                content = input,
            )
        }
    }
}

@Preview(name = "Bottom search", locale = "ru", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun BottomSearchPreview() {
    MaterialTheme {
        SearchLayout(fieldAtBottom = true, input = { SearchInput("", {}, remember { FocusRequester() }, {}) }) {
            SearchHint(Symbols.search, stringResource(R.string.search_start_typing))
        }
    }
}

@Composable
private fun SearchInput(query: String, onQueryChange: (String) -> Unit, focusRequester: FocusRequester, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchIconButton(Symbols.arrow_back, stringResource(R.string.tab_bar_back), onBack)
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f).focusRequester(focusRequester),
            textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
            cursorBrush = SolidColor(cs.primary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.chat_info_members_search_hint),
                            color = cs.outline,
                            fontSize = 16.sp,
                        )
                    }
                    input()
                }
            },
        )
        if (query.isNotEmpty()) {
            SearchIconButton(Symbols.close, stringResource(R.string.search_clear_query)) { onQueryChange("") }
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

@Composable
private fun SearchBody(
    query: String,
    loading: Boolean,
    results: SearchResults,
    onChat: (Long) -> Unit,
    onContact: (Long, String, String?) -> Unit,
) {
    if (query.isEmpty()) {
        SearchHint(Symbols.search, stringResource(R.string.search_start_typing))
        return
    }
    if (results.isEmpty && loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(36.dp), strokeWidth = 3.dp)
        }
        return
    }
    if (results.isEmpty) {
        SearchHint(Symbols.search_off, stringResource(R.string.search_nothing_found))
        return
    }

    LazyColumn(Modifier.fillMaxSize()) {
        if (loading) {
            item(key = "loading") {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            }
        }
        results.phone?.let { hit ->
            item(key = "phone_header") { SearchSection(stringResource(R.string.search_section_by_phone)) }
            item(key = "phone_${hit.id}") {
                SearchResultTile(
                    name = hit.name,
                    avatarUrl = hit.avatarUrl,
                    subtitle = hit.phone,
                    onTap = { onContact(hit.id, hit.name, hit.avatarUrl) },
                )
            }
        }
        if (results.contacts.isNotEmpty()) {
            item(key = "contacts_header") { SearchSection(stringResource(R.string.contacts_title)) }
            items(results.contacts.distinctBy { it.id }, key = { "contact_${it.id}" }) { contact ->
                ContactResult(contact, onContact)
            }
        }
        if (results.chats.isNotEmpty()) {
            item(key = "chats_header") { SearchSection(stringResource(R.string.chats_title)) }
            items(results.chats.distinctBy { it.id }, key = { "chat_${it.id}" }) { chat ->
                ChatResult(chat, onChat)
            }
        }
        if (results.messages.isNotEmpty()) {
            item(key = "messages_header") { SearchSection(stringResource(R.string.search_section_messages)) }
            items(
                results.messages.distinctBy { "${it.chatId}_${it.messageId ?: it.time}" },
                key = { "message_${it.chatId}_${it.messageId ?: it.time}" },
            ) { message ->
                val meta = LocalAccountSession.current.chats.meta(message.chatId)
                SearchResultTile(
                    name = meta?.title ?: stringResource(R.string.chat_title_unknown),
                    avatarUrl = meta?.avatarUrl,
                    subtitle = message.text,
                    verified = meta?.verified == true,
                    onTap = { onChat(message.chatId) },
                )
            }
        }
        if (results.publicChats.isNotEmpty()) {
            item(key = "public_header") { SearchSection(stringResource(R.string.chats_global_search)) }
            items(results.publicChats.distinctBy { it.id }, key = { "public_${it.id}" }) { hit ->
                SearchResultTile(
                    name = hit.title,
                    avatarUrl = hit.avatarUrl,
                    subtitle = hit.subtitle,
                    onTap = { onChat(hit.id) },
                )
            }
        }
        item(key = "bottom_space") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ContactResult(contact: ContactEntry, onContact: (Long, String, String?) -> Unit) {
    SearchResultTile(
        name = contact.name,
        avatarUrl = contact.avatarUrl,
        subtitle = contact.phone,
        verified = contact.isVerified,
        onTap = { onContact(contact.id, contact.name, contact.avatarUrl) },
    )
}

@Composable
private fun ChatResult(chat: ChatPreview, onChat: (Long) -> Unit) {
    SearchResultTile(
        name = chat.displayName(),
        avatarUrl = chat.avatarUrl,
        subtitle = chat.preview.label(),
        verified = chat.isVerified,
        onTap = { onChat(chat.id) },
    )
}

@Composable
private fun SearchSection(title: String) {
    val cs = MaterialTheme.colorScheme
    Text(
        text = title,
        color = cs.primary,
        fontSize = 13.sp,
        fontWeight = FontWeight.W600,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun SearchResultTile(
    name: String,
    avatarUrl: String?,
    subtitle: String?,
    verified: Boolean = false,
    onTap: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(name = name, size = 48.dp, avatarUrl = avatarUrl)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name.ifEmpty { stringResource(R.string.chat_untitled) },
                    color = cs.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.W500,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (verified) {
                    Spacer(Modifier.width(4.dp))
                    SymbolIcon(
                        Symbols.verified,
                        color = cs.primary,
                        size = 16.dp,
                        fill = true,
                        weight = 600,
                    )
                }
            }
            val trimmedSubtitle = subtitle?.trim()
            if (!trimmedSubtitle.isNullOrEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = trimmedSubtitle,
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SearchHint(icon: Int, text: String) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SymbolIcon(icon, color = cs.outline, size = 48.dp)
            Spacer(Modifier.height(12.dp))
            Text(text, color = cs.outline, fontSize = 15.sp)
        }
    }
}

@Composable
private fun SearchIconButton(icon: Int, label: String, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(icon, color = cs.onSurface, size = 24.dp, modifier = Modifier.clearAndSetSemantics { contentDescription = label })
    }
}
