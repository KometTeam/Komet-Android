package pw.komet.app.frontend.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.contacts.BlockedPerson
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/** Port of `blacklist_screen.dart`: who is blocked, each with "Unblock". */
@Composable
fun BlacklistScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    var people by remember { mutableStateOf<List<BlockedPerson>?>(null) }
    var busy by remember { mutableStateOf<Long?>(null) }
    val loadError = stringResource(R.string.blacklist_load_error)
    val unblocked = stringResource(R.string.chat_info_unblock_done)
    val failed = stringResource(R.string.chat_info_block_failed)
    val fallbackName = stringResource(R.string.max_link_profile_fallback)

    LaunchedEffect(Unit) {
        account.blacklist.load()
            .onSuccess { people = it }
            .onFailure {
                people = emptyList()
                showNotification(loadError)
            }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.security_blacklist_title), onBack = onBack)
        val list = people
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(32.dp), color = cs.primary)
            }
            list.isEmpty() -> Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SymbolIcon(Symbols.block, color = cs.outline, size = 48.dp)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.blacklist_empty), color = cs.onSurfaceVariant, fontSize = 15.sp)
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { person ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val name = person.name ?: fallbackName
                        ContactAvatar(name, size = 48.dp, avatarUrl = person.avatarUrl)
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = name,
                            color = cs.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.W500,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = busy == null,
                            onClick = {
                                busy = person.id
                                scope.launch {
                                    val error = account.blacklist.setBlocked(person.id, blocked = false)
                                    busy = null
                                    if (error == null) {
                                        people = people?.filterNot { it.id == person.id }
                                        showNotification(unblocked)
                                    } else {
                                        showNotification(failed)
                                    }
                                }
                            },
                        ) {
                            if (busy == person.id) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = cs.primary, strokeWidth = 2.dp)
                            } else {
                                Text(stringResource(R.string.chat_info_menu_unblock), color = cs.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
