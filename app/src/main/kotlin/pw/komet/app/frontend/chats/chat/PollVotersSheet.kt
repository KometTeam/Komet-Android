package pw.komet.app.frontend.chats.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.chats.PollAnswer
import pw.komet.app.data.chats.PollVoter
import pw.komet.app.data.chats.PollVoterPage
import pw.komet.app.data.chats.PollVoterQuery
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.info.ChatInfoScreen
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.observedContacts
import pw.komet.app.frontend.settings.EditProfileScreen
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.ui.format.formatDateTimeWords
import pw.komet.app.ui.theme.UnboundedFontFamily

internal class PollVotersState(private val fetch: suspend (Long) -> PollVoterPage) {
    private val seenMarkers = mutableSetOf<Long>()
    var voters by mutableStateOf(emptyList<PollVoter>())
        private set
    var voteCount by mutableStateOf<Long?>(null)
        private set
    var nextMarker by mutableStateOf<Long?>(0L)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    suspend fun load() {
        val marker = nextMarker ?: return
        if (loading) return
        loading = true
        failed = false
        try {
            val page = fetch(marker)
            voters = (voters + page.voters).distinctBy { it.userId }
            voteCount = page.voteCount
            nextMarker = page.nextMarker?.takeIf { it > 0L && seenMarkers.add(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
}

private val SheetPadding = 16.dp
private val SheetMaxHeight = 448.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PollVotersSheet(query: PollVoterQuery, answer: PollAnswer, onDismiss: () -> Unit) {
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val scope = rememberCoroutineScope()
    val state = remember(account, query) { PollVotersState { marker -> account.polls.voters(query, marker) } }
    LaunchedEffect(state.voters) {
        val ids = state.voters.mapTo(mutableSetOf()) { it.userId }
        ids.remove(account.accountId)
        if (ids.isNotEmpty()) account.contacts.resolve(ids)
    }
    val profile by account.profile.profile.collectAsStateWithLifecycle()
    val total = state.voteCount ?: answer.voteCount.toLong()
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.surfaceContainerLow) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = SheetMaxHeight)) {
            item {
                Column(Modifier.padding(horizontal = SheetPadding)) {
                    Text(
                        text = stringResource(R.string.poll_voters),
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = UnboundedFontFamily,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(answer.text, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = pluralStringResource(R.plurals.poll_votes, total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), total),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            items(state.voters, key = { it.userId }) { voter ->
                val own = voter.userId == account.accountId
                val contact = observedContacts().get(voter.userId)
                val name = (if (own) profile?.fullName else contact?.name)?.takeIf(String::isNotBlank)
                    ?: stringResource(R.string.user_placeholder_name, voter.userId)
                val avatar = if (own) profile?.avatarUrl else contact?.avatarUrl
                PollVoterRow(name, avatar, voter.timestamp) {
                    val target = navigator ?: return@PollVoterRow
                    onDismiss()
                    if (own) {
                        target.push("EditProfile") { EditProfileScreen(onBack = { target.pop() }) }
                    } else {
                        account.chats.rememberDialog(voter.userId, contact?.name.orEmpty(), avatar)
                        target.pushProfile("ChatInfo") {
                            ChatInfoScreen(chatId = voter.userId xor account.accountId, onBack = { target.pop() })
                        }
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(SheetPadding), horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        state.failed -> {
                            Text(stringResource(R.string.poll_voters_failed), color = cs.error)
                            TextButton(onClick = { scope.launch { state.load() } }) {
                                Text(stringResource(R.string.attach_sheet_retry))
                            }
                        }
                        state.nextMarker != null -> {
                            LaunchedEffect(state, state.nextMarker) { state.load() }
                            CircularProgressIndicator()
                        }
                        state.voters.isEmpty() -> Text(stringResource(R.string.poll_voters_empty), color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun PollVoterRow(name: String, avatar: String?, timestamp: Long?, onProfile: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(
            role = Role.Button,
            onClickLabel = stringResource(R.string.contact_bubble_open_profile),
            onClick = onProfile,
        ),
        leadingContent = { ContactAvatar(name, avatarUrl = avatar, modifier = Modifier.clearAndSetSemantics {}) },
        headlineContent = { Text(name) },
        supportingContent = timestamp?.let { time -> { Text(formatDateTimeWords(time)) } },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    )
}

@Preview(widthDp = 360)
@Preview(widthDp = 600, fontScale = 2f, locale = "ru", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Preview(widthDp = 840)
@Composable
private fun PollVoterPreview() {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        PollVoterRow(stringResource(R.string.user_placeholder_name, 123L), null, 1799000000123L) {}
    }
}
