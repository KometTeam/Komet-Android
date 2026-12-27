package pw.komet.app.frontend.chats.info

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.data.chats.CommonGroup
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.contacts.ContactAvatar

internal class ProfileCommonGroups(private val account: AccountSession, private val peerId: Long) {
    var groups by mutableStateOf(emptyList<CommonGroup>())
        private set
    var nextMarker by mutableStateOf<String?>(null)
        private set
    private val seenMarkers = mutableSetOf<String>()

    suspend fun load(marker: String?): Boolean {
        val page = try {
            account.chats.commonGroups(peerId, marker)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }
        currentCoroutineContext().ensureActive()
        groups = (groups + page.groups).distinctBy(CommonGroup::id)
        if (marker != null) seenMarkers.add(marker)
        nextMarker = page.nextMarker?.takeUnless { it in seenMarkers }
        return true
    }
}

@Composable
internal fun rememberProfileCommonGroups(peerId: Long?): ProfileCommonGroups? {
    val account = LocalAccountSession.current
    val state = remember(account, peerId) { peerId?.let { ProfileCommonGroups(account, it) } }
    LaunchedEffect(state) {
        if (state == null) return@LaunchedEffect
        Api.authorized.first { it }
        do {
            if (!state.load(state.nextMarker)) return@LaunchedEffect
        } while (state.groups.isEmpty() && state.nextMarker != null)
    }
    return state
}

internal fun LazyListScope.commonGroupItems(state: ProfileCommonGroups, onOpen: (CommonGroup) -> Unit) {
    items(state.groups, key = { "shared:groups:${it.id}" }) { group ->
        val title = group.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.chat_title_unknown)
        ListItem(
            modifier = Modifier.clickable { onOpen(group) },
            leadingContent = { ContactAvatar(title, avatarUrl = group.avatarUrl) },
            headlineContent = {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            supportingContent = {
                Text(pluralStringResource(R.plurals.chat_members_count, group.members, group.members))
            },
        )
    }
    val marker = state.nextMarker ?: return
    item(key = "shared:groups:more") {
        var failed by remember(state, marker) { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (failed) {
                TextButton(onClick = { failed = false }) { Text(stringResource(R.string.send_failed_retry)) }
            } else {
                LaunchedEffect(state, marker) { failed = !state.load(marker) }
                CircularProgressIndicator()
            }
        }
    }
}
