package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.background
import java.util.TimeZone
import java.util.Calendar
import pw.komet.app.ui.theme.UnboundedFontFamily
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.TextButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePicker
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.data.chats.ChatMeta
import pw.komet.app.data.chats.MessageSearchHit
import pw.komet.app.data.chats.MessageSearchParser
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.observedContacts
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.formatDaySeparator

@Composable
fun ChatSearchBar(search: ChatSearch, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Column(Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                SymbolIcon(Symbols.arrow_back, color = cs.onSurface)
            }
            BasicTextField(
                value = search.query,
                onValueChange = search::onQueryChanged,
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp, lineHeight = 19.2.sp),
                cursorBrush = SolidColor(cs.primary),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search.submit() }),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (search.query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.chat_search_hint),
                                color = cs.onSurfaceVariant,
                                fontSize = 16.sp,
                                lineHeight = 19.2.sp,
                            )
                        }
                        field()
                    }
                },
            )
            IconButton(onClick = search::submit) {
                SymbolIcon(Symbols.search, color = cs.onSurface)
            }
        }
    }
}

@Composable
fun ChatSearchResults(
    search: ChatSearch,
    myId: Long,
    meta: ChatMeta?,
    onOpen: (MessageSearchHit) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(cs.surface)) {
        when {
            search.results.isNotEmpty() -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
            ) {
                items(search.results, key = { it.messageId }) { hit ->
                    SearchResultTile(hit, myId, meta, onOpen)
                }
            }
            search.loading -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(26.dp),
                color = cs.onSurfaceVariant,
                strokeWidth = 2.5.dp,
            )
            search.performed -> Text(
                text = stringResource(R.string.chat_search_nothing),
                color = cs.onSurfaceVariant,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }
    }
}

@Composable
private fun SearchResultTile(
    hit: MessageSearchHit,
    myId: Long,
    meta: ChatMeta?,
    onOpen: (MessageSearchHit) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sender = searchSender(hit.senderId, myId, meta)
    val name = sender.first
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(hit) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ContactAvatar(name = name, size = 44.dp, avatarUrl = sender.second)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    color = cs.primary,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.W600,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatDaySeparator(hit.time),
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 14.4.sp,
                )
            }
            Text(
                    text = highlightedText(hit.text, MessageSearchParser.highlightRanges(hit.text, hit.highlights), cs.primary),
                color = cs.onSurface,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Mirrors the original: yourself, then the address book, then the dialog's own peer. A
 * channel's posts name no sender (it is 0), so they are the channel's own.
 */
@Composable
private fun searchSender(senderId: Long, myId: Long, meta: ChatMeta?): Pair<String, String?> {
    val account = LocalAccountSession.current
    val contact = observedContacts().get(senderId)
    if (senderId == myId) {
        val profile by account.profile.profile.collectAsStateWithLifecycle()
        return stringResource(R.string.playback_pill_you) to
            (contact?.avatarUrl ?: profile?.avatarUrl)
    }
    val speaksAsChat = meta?.type == "CHANNEL" || senderId == 0L
    if (speaksAsChat && meta?.title != null) return meta.title to meta.avatarUrl
    val fallbackName = if (meta?.type == "DIALOG") meta.title else null
    val name = contact?.name
        ?: fallbackName
        ?: stringResource(R.string.user_placeholder_name, senderId)
    val avatar = contact?.avatarUrl ?: meta?.avatarUrl?.takeIf { meta.type == "DIALOG" }
    return name to avatar
}

internal fun highlightedText(text: String, ranges: List<IntRange>, accent: Color): AnnotatedString {
    if (ranges.isEmpty()) return AnnotatedString(text)
    val style = SpanStyle(
        color = accent,
        fontWeight = FontWeight.W600,
        background = accent.copy(alpha = 0.18f),
    )
    return AnnotatedString.Builder(text).apply {
        ranges.forEach { addStyle(style, it.first, it.last + 1) }
    }.toAnnotatedString()
}

/**
 * Telegram's search bar in the composer's place (deviation: the original has the list
 * alone): the calendar that jumps to a date, which hit of how many is shown, the list toggle,
 * and the arrows to the older and the newer hit. A step hides the keyboard, as Telegram's.
 */
@Composable
fun ChatSearchNavigator(search: ChatSearch, onJumpToDate: (Long) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    var picking by remember { mutableStateOf(false) }
    val hairline = cs.outlineVariant.copy(alpha = 0.4f)
    Row(
        Modifier
            .fillMaxWidth()
            .background(cs.surface)
            .drawBehind { drawLine(hairline, Offset.Zero, Offset(size.width, 0f), 0.5.dp.toPx()) }
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .height(NAVIGATOR_HEIGHT)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { picking = true }) {
            SymbolIcon(Symbols.calendar_month, color = cs.onSurfaceVariant)
        }
        Box(Modifier.weight(1f).padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
            when {
                search.loading -> CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = cs.onSurfaceVariant,
                    strokeWidth = 2.dp,
                )
                search.current != null -> Text(
                    stringResource(R.string.chat_search_counter, search.index + 1, search.total),
                    color = cs.onSurface,
                    fontSize = 15.sp,
                )
                search.performed -> Text(
                    stringResource(R.string.chat_search_nothing),
                    color = cs.onSurfaceVariant,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (search.results.isNotEmpty()) {
            IconButton(onClick = search::toggleList) {
                SymbolIcon(
                    Symbols.format_list_bulleted,
                    color = if (search.showingList) cs.primary else cs.onSurfaceVariant,
                )
            }
        }
        IconButton(
            onClick = {
                focus.clearFocus()
                search.older()
            },
            enabled = search.canOlder,
        ) {
            SymbolIcon(Symbols.keyboard_arrow_up, color = cs.onSurfaceVariant.copy(alpha = if (search.canOlder) 1f else 0.38f))
        }
        IconButton(
            onClick = {
                focus.clearFocus()
                search.newer()
            },
            enabled = search.canNewer,
        ) {
            SymbolIcon(Symbols.keyboard_arrow_down, color = cs.onSurfaceVariant.copy(alpha = if (search.canNewer) 1f else 0.38f))
        }
    }
    if (picking) {
        JumpToDateDialog(
            onDismiss = { picking = false },
            onPick = { dayStart ->
                picking = false
                focus.clearFocus()
                search.hideList()
                onJumpToDate(dayStart)
            },
        )
    }
}

/** A day up to today; [onPick] gets the local midnight that starts it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JumpToDateDialog(onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val today = remember { System.currentTimeMillis() }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = today,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPick(localDayStart(it)) } }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    ) {
        DatePicker(
            state = state,
            title = {
                Text(
                    stringResource(R.string.chat_search_jump_to_date),
                    modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                    fontFamily = UnboundedFontFamily,
                )
            },
        )
    }
}

/** The picker answers with midnight UTC of the chosen day; the chat's days are local. */
internal fun localDayStart(utcMidnight: Long): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMidnight }
    return Calendar.getInstance().apply {
        clear()
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private val NAVIGATOR_HEIGHT = 51.dp

