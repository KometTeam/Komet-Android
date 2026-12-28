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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.data.chats.MessageSearchParser
import pw.komet.app.data.contacts.ContactEntry
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.chats.chat.MessageTarget
import pw.komet.app.frontend.chats.chat.highlightedText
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
    val online by Api.authorized.collectAsStateWithLifecycle()
    val encryptedChats by account.crypto.encryptedChats.collectAsStateWithLifecycle()
    val savedMessagesTitle = stringResource(R.string.chat_title_saved_messages)

    val entrance = LocalScreenTransitionProgress.current
    LaunchedEffect(fieldAtBottom) {
        if (fieldAtBottom) snapshotFlow { entrance.value }.first { it >= 1f }
        focusRequester.requestFocus()
    }

    val keyboard = LocalSoftwareKeyboardController.current

    fun openChat(chatId: Long, openAt: MessageTarget? = null) {
        val target = navigator ?: return
        keyboard?.hide()
        target.push("Chat") { ChatScreen(chatId = chatId, onBack = { target.pop() }, openAt = openAt) }
    }

    fun openContact(id: Long, name: String, avatarUrl: String?) {
        account.chats.rememberDialog(id, name, avatarUrl)
        openChat(id xor account.accountId)
    }

    SearchLayout(fieldAtBottom, input = { SearchInput(query, { query = it }, focusRequester, onBack) }) {
        val text = query
        if (text.isBlank()) {
            SearchHint(Symbols.search, stringResource(R.string.search_start_typing))
        } else key(service, text, online, encryptedChats, savedMessagesTitle) {
            val scope = rememberCoroutineScope()
            val messages = remember { if (online) GlobalMessageSearch(text, service::messages) else null }
            var results by remember { mutableStateOf<SearchResults?>(null) }
            LaunchedEffect(Unit) {
                delay(300)
                if (messages != null) launch { messages.load() }
                results = try {
                    service.search(text, online, savedMessagesTitle)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    SearchResults.Empty
                }
            }
            SearchBody(
                query = text.trim(),
                loading = results == null,
                results = results ?: SearchResults.Empty,
                messages = messages?.results ?: MessageResults(),
                onMore = { scope.launch { messages?.load() } },
                onChat = { openChat(it) },
                onMessage = { openChat(it.chatId, it.target) },
                onContact = ::openContact,
            )
        }
    }
}

@Composable
private fun SearchLayout(fieldAtBottom: Boolean, input: @Composable () -> Unit, results: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(cs.surface).safeDrawingPadding()) {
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
    messages: MessageResults,
    onMore: () -> Unit,
    onChat: (Long) -> Unit,
    onMessage: (MessageSearchHit) -> Unit,
    onContact: (Long, String, String?) -> Unit,
) {
    val empty = results.isEmpty && messages.hits.isEmpty()
    if (loading || (empty && messages.loading)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(36.dp), strokeWidth = 3.dp)
        }
        return
    }
    if (empty && !messages.hasMore) {
        SearchHint(Symbols.search_off, stringResource(R.string.search_nothing_found))
        return
    }

    val chats = LocalAccountSession.current.chats
    val main by chats.chats.collectAsStateWithLifecycle()
    val archived by chats.archivedChats.collectAsStateWithLifecycle()
    val byId = remember(main, archived) {
        buildMap<Long, ChatPreview> {
            archived.associateByTo(this) { it.id }
            main.associateByTo(this) { it.id }
        }
    }

    fun preview(id: Long, local: ChatPreview? = null, public: PublicChatSearchHit? = null) =
        searchChatPreview(id, byId[id] ?: local, public) { chats.meta(id) }

    LazyColumn(Modifier.fillMaxSize()) {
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
                ChatResult(
                    chat = preview(chat.id, local = chat),
                    subtitle = chat.preview.label(),
                    onTap = { onChat(chat.id) },
                )
            }
        }
        if (results.publicChats.isNotEmpty()) {
            item(key = "public_header") { SearchSection(stringResource(R.string.chats_global_search)) }
            items(results.publicChats.distinctBy { it.id }, key = { "public_${it.id}" }) { hit ->
                ChatResult(
                    chat = preview(hit.id, public = hit),
                    subtitle = hit.subtitle,
                    onTap = { onChat(hit.id) },
                )
            }
        }
        if (messages.hits.isNotEmpty() || messages.hasMore) {
            item(key = "messages_header") { SearchSection(stringResource(R.string.search_section_messages)) }
            items(messages.hits, key = { "message_${it.chatId}_${it.messageId}" }) { message ->
                ChatResult(
                    chat = preview(message.chatId),
                    subtitle = message.text,
                    highlights = message.highlights,
                    query = query,
                    onTap = { onMessage(message) },
                )
            }
            if (messages.hasMore) {
                item(key = "messages_more") {
                    if (messages.autoLoad) LaunchedEffect(messages.pages) { onMore() }
                    if (messages.loading || messages.autoLoad) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    } else {
                        TextButton(onClick = onMore, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(if (messages.failed) R.string.search_messages_retry else R.string.shared_load_more))
                        }
                    }
                }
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
private fun ChatResult(
    chat: ChatPreview,
    subtitle: String?,
    highlights: List<String> = emptyList(),
    query: String? = null,
    onTap: () -> Unit,
) {
    SearchResultTile(
        name = chat.displayName(),
        avatarUrl = chat.avatarUrl,
        savedMessages = chat.isSavedMessages,
        subtitle = subtitle,
        verified = chat.isVerified,
        highlights = highlights,
        query = query,
        onTap = onTap,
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
    savedMessages: Boolean = false,
    highlights: List<String> = emptyList(),
    query: String? = null,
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
        ContactAvatar(name = name, size = 48.dp, avatarUrl = avatarUrl, savedMessages = savedMessages)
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
                    text = remember(trimmedSubtitle, highlights, query, cs.primary) {
                        if (query == null) AnnotatedString(trimmedSubtitle)
                        else highlightedSnippet(trimmedSubtitle, highlights, query, cs.primary)
                    },
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                    maxLines = if (query == null) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun highlightedSnippet(text: String, highlights: List<String>, query: String, accent: Color): AnnotatedString {
    val ranges = MessageSearchParser.highlightRanges(text, highlights).ifEmpty {
        MessageSearchParser.highlightRanges(text, query.split(Regex("\\s+")))
    }
    val first = ranges.firstOrNull()?.first ?: return AnnotatedString(text)
    val styled = highlightedText(text.replace('\n', ' ').replace('\r', ' '), ranges, accent)
    if (first <= 16) return styled
    val start = first - 12
    val from = if (text[start].isLowSurrogate()) start - 1 else start
    return AnnotatedString("…") + styled.subSequence(from, styled.length)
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
