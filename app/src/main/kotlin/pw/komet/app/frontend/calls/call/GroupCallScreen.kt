package pw.komet.app.frontend.calls.call

import android.app.KeyguardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.core.calls.CallManager
import pw.komet.app.core.calls.CallPhase
import pw.komet.app.core.calls.CallState
import pw.komet.app.core.calls.GroupCall
import pw.komet.app.core.security.AppLock
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.safeBarsPadding
import pw.komet.app.ui.theme.UnboundedFontFamily

private val ParticipantGap = 12.dp
private val ParticipantAvatarSize = 72.dp
private val ParticipantMinWidth = 128.dp

@Composable
internal fun GroupCallScreen(state: CallState, group: GroupCall, account: AccountSession?, onMinimize: () -> Unit) {
    val title = group.title ?: stringResource(R.string.call_link_group_call)
    val route by CallManager.router.route.collectAsStateWithLifecycle()
    val routes by CallManager.router.available.collectAsStateWithLifecycle()
    val profile = account?.profile?.profile?.collectAsStateWithLifecycle()?.value
    val revision = account?.contacts?.revision?.collectAsStateWithLifecycle()?.value
    val users = remember(group.participants) {
        group.participants.filterNot { it.self }.mapNotNullTo(mutableSetOf()) { it.userId }
    }
    LaunchedEffect(account, users) {
        if (users.isNotEmpty()) account?.contacts?.resolve(users)
    }
    val contacts = remember(account, revision, users) { users.associateWith { account?.contacts?.get(it) } }
    PeerTheme(title) {
        val cs = MaterialTheme.colorScheme
        Column(
            Modifier.fillMaxSize().background(cs.surface).safeBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TopRow(state, onMinimize) {
                if (state.phase == CallPhase.Active && state.conversationId != null) {
                    InviteActions(state.conversationId)
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(ParticipantMinWidth),
                modifier = Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = ParticipantGap),
                horizontalArrangement = Arrangement.spacedBy(ParticipantGap),
                verticalArrangement = Arrangement.spacedBy(ParticipantGap),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Text(
                            title,
                            Modifier.fillMaxWidth(),
                            color = cs.onSurface,
                            style = MaterialTheme.typography.headlineSmall,
                            fontFamily = UnboundedFontFamily,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        StatusLine(state)
                    }
                }
                if (state.phase == CallPhase.Active && group.participants.none { !it.self }) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            stringResource(R.string.call_group_waiting_participants),
                            color = cs.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                items(group.participants, key = { "${it.device.kind}:${it.device.signalingId}:${it.device.index}" }) { member ->
                    val contact = member.userId?.let(contacts::get)
                    val name = when {
                        member.self -> stringResource(R.string.call_participant_you)
                        !contact?.name.isNullOrBlank() -> contact.name
                        member.userId != null -> stringResource(R.string.user_placeholder_name, member.userId)
                        else -> stringResource(R.string.call_participant_fallback)
                    }
                    val network = group.network[member.device]
                    ParticipantTile(
                        name = name,
                        avatar = if (member.self) profile?.avatarUrl else contact?.avatarUrl,
                        avatarName = if (member.self) profile?.fullName?.takeIf { it.isNotBlank() } ?: name else name,
                        muted = if (member.self) state.muted else member.muted == true,
                        speaking = member.device in group.speaking,
                        dominant = group.dominant == member.device,
                        poorConnection = network?.bad == true || network?.stalled == true,
                    )
                }
            }
            Box(Modifier.widthIn(max = 480.dp)) {
                ActiveControls(
                    state, route, routes,
                    onHangUp = CallManager::hangUp,
                    onResume = CallManager::resume,
                    onMute = CallManager::setMuted,
                    onRoute = CallManager.router::select,
                )
            }
            Spacer(Modifier.height(ParticipantGap))
        }
    }
}

@Composable
private fun ParticipantTile(
    name: String,
    avatar: String?,
    avatarName: String,
    muted: Boolean,
    speaking: Boolean,
    dominant: Boolean,
    poorConnection: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    val highlighted = speaking && !muted
    val shape = MaterialTheme.shapes.large
    val emphasis = if (highlighted) Modifier.border(if (dominant) 3.dp else 2.dp, cs.primary, shape) else Modifier
    Column(
        Modifier.background(cs.surfaceContainerHigh, shape).then(emphasis).padding(ParticipantGap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            ContactAvatar(name = avatarName, size = ParticipantAvatarSize, avatarUrl = avatar)
            if (muted) {
                val label = stringResource(R.string.call_peer_mic_off)
                SymbolIcon(
                    Symbols.mic_off,
                    color = cs.onErrorContainer,
                    modifier = Modifier.align(Alignment.BottomEnd).background(cs.errorContainer, CircleShape)
                        .padding(4.dp).semantics { contentDescription = label },
                    size = 18.dp,
                )
            }
        }
        Text(name, color = cs.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val status = when {
            poorConnection -> stringResource(R.string.call_quality_poor)
            highlighted -> stringResource(R.string.group_call_speaking)
            else -> ""
        }
        Text(status, color = if (poorConnection) cs.error else cs.primary, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun InviteActions(id: String) {
    val context = LocalContext.current
    val notify = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    if (locked) return
    var menu by remember(id) { mutableStateOf(false) }
    var loading by remember(id) { mutableStateOf(false) }
    val label = stringResource(R.string.call_participants_invite_link)
    fun invite(share: Boolean) {
        menu = false
        if (loading) return
        loading = true
        scope.launch {
            try {
                val link = CallManager.invite(id)
                if (CallManager.state.value?.conversationId != id || AppLock.locked.value ||
                    context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
                ) return@launch
                when {
                    link == null -> notify(context.getString(R.string.group_call_invite_failed))
                    share -> if (!shareCallLink(context, link)) notify(context.getString(R.string.max_link_share_failed))
                    else -> notify(context.getString(if (copyCallLink(context, link)) R.string.shared_link_copied else R.string.call_link_copy_failed))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notify(context.getString(R.string.group_call_invite_failed))
            } finally {
                loading = false
            }
        }
    }
    Box {
        IconButton(onClick = { menu = true }, enabled = !loading, modifier = Modifier.semantics { contentDescription = label }) {
            if (loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else SymbolIcon(Symbols.link, color = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.shared_copy_link)) }, onClick = { invite(false) })
            DropdownMenuItem(text = { Text(stringResource(R.string.group_invite_share)) }, onClick = { invite(true) })
        }
    }
}
