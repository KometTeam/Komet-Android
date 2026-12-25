package pw.komet.app.frontend.chats.chat.attach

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.R
import pw.komet.app.data.contacts.ContactEntry
import pw.komet.app.data.contacts.ContactSearch
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * The sheet's contact tab, the original's `ContactPickerPage`: the address book sorted by
 * name under a search field (name or phone), a tap sending that person's card.
 */
@Composable
internal fun ContactPickerPage(
    bottomReserve: Dp,
    onPick: (ContactEntry) -> Unit,
    selected: Set<Long>? = null,
    maxSelected: Int = Int.MAX_VALUE,
) {
    val cs = MaterialTheme.colorScheme
    val repository = LocalAccountSession.current.contacts
    LaunchedEffect(Unit) { runCatching { repository.ensureAddressBook() } }
    val book by repository.addressBook.collectAsStateWithLifecycle()
    val loaded by repository.loaded.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val sorted = remember(book) { book.sortedBy { it.name.lowercase() } }
    val visible = remember(sorted, query) { ContactSearch.filter(sorted, query) }

    Column(Modifier.fillMaxSize().padding(bottom = bottomReserve)) {
        TextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = {
                Text(stringResource(R.string.attach_sheet_contact_search_hint), color = cs.onSurfaceVariant, fontSize = 15.sp)
            },
            leadingIcon = { SymbolIcon(Symbols.search, color = cs.onSurfaceVariant, size = 20.dp) },
            textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
            shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = cs.surfaceContainerHighest,
                unfocusedContainerColor = cs.surfaceContainerHighest,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp),
        )
        when {
            visible.isEmpty() && !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(36.dp), color = cs.primary)
            }
            visible.isEmpty() -> Box(Modifier.fillMaxSize().padding(horizontal = 32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SymbolIcon(Symbols.person_off, color = cs.onSurfaceVariant, size = 48.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(
                            if (book.isEmpty()) R.string.attach_sheet_no_contacts else R.string.attach_sheet_no_contacts_found,
                        ),
                        color = cs.onSurfaceVariant,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
                items(visible, key = ContactEntry::id) { contact ->
                    val checked = selected?.contains(contact.id)
                    ContactPickerRow(contact, checked, selected == null || checked == true || selected.size < maxSelected) { onPick(contact) }
                }
            }
        }
    }
}

@Composable
private fun ContactPickerRow(contact: ContactEntry, checked: Boolean?, enabled: Boolean, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onTap)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(contact.name, size = 44.dp, avatarUrl = contact.avatarUrl)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    contact.name,
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.W500,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (contact.isVerified) {
                    Spacer(Modifier.width(4.dp))
                    SymbolIcon(Symbols.verified, color = cs.primary, size = 14.dp, fill = true, weight = 600)
                }
            }
            if (contact.phone.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(contact.phone, color = cs.onSurfaceVariant, fontSize = 12.sp, maxLines = 1)
            }
        }
        if (checked != null) Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
