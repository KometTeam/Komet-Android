package pw.komet.app.frontend.calls.call

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.R
import pw.komet.app.core.calls.CallManager
import pw.komet.app.core.calls.CallPhase
import pw.komet.app.core.calls.OngoingCall
import pw.komet.app.data.chats.ChatGroupCall
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.observedContacts
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

@Composable
internal fun CallBar(room: ChatGroupCall? = null, onJoin: (() -> Unit)? = null) {
    val ongoing by CallManager.ongoing.collectAsStateWithLifecycle()
    val call = ongoing
    if (call != null) {
        val context = LocalContext.current
        val name = if (call.group) {
            call.title ?: stringResource(R.string.call_link_group_call)
        } else {
            observedContacts().get(call.peerId)?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.call_unknown_name)
        }
        OngoingBar(
            call, name,
            onOpen = { CallManager.openScreen(context) },
            onMute = {
                val current = CallManager.state.value
                if (current?.key == call.key && !current.held) CallManager.setMuted(!call.muted)
            },
            onEnd = { if (CallManager.state.value?.key == call.key) CallManager.hangUp() },
        )
    } else if (room != null && onJoin != null) {
        JoinBar(room, onJoin)
    }
}

@Composable
private fun OngoingBar(call: OngoingCall, name: String, onOpen: () -> Unit, onMute: () -> Unit, onEnd: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val incoming = call.phase == CallPhase.Incoming
    val openLabel = stringResource(R.string.group_call_return)
    val endLabel = stringResource(when {
        incoming -> R.string.call_decline
        call.group -> R.string.group_call_leave
        else -> R.string.call_end_button
    })
    Row(
        Modifier.fillMaxWidth().background(cs.primaryContainer)
            .clickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpen)
            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(if (call.video) Symbols.videocam else Symbols.phone_in_talk, cs.onPrimaryContainer, modifier = Modifier.padding(horizontal = 8.dp))
        val status = if (call.held) stringResource(R.string.call_status_on_hold) else when (call.phase) {
            CallPhase.Active -> elapsed(call.connectedAt)
            CallPhase.Incoming -> stringResource(if (call.video) R.string.call_incoming_video else R.string.call_incoming)
            CallPhase.Requesting, CallPhase.Ringing -> stringResource(R.string.call_status_ringing)
            CallPhase.Connecting -> stringResource(R.string.call_status_connecting)
            CallPhase.Ended -> stringResource(R.string.call_status_ended)
        }
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(
                name, color = cs.onPrimaryContainer, style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                status, color = cs.onPrimaryContainer,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (!incoming && !call.held) {
            val muteLabel = stringResource(if (call.muted) R.string.call_unmute else R.string.call_mute)
            IconButton(onClick = onMute, modifier = Modifier.semantics { contentDescription = muteLabel }) {
                SymbolIcon(if (call.muted) Symbols.mic_off else Symbols.mic, cs.onPrimaryContainer)
            }
        }
        IconButton(onClick = onEnd, modifier = Modifier.semantics { contentDescription = endLabel }) {
            SymbolIcon(Symbols.call_end, cs.error)
        }
    }
}

@Composable
private fun JoinBar(room: ChatGroupCall, onJoin: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val contacts = observedContacts()
    val preview = room.previewIds.mapNotNull { contacts.get(it) }.take(2)
    Row(
        Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (preview.isEmpty()) SymbolIcon(Symbols.phone_in_talk, cs.primary)
        else Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            preview.forEach { ContactAvatar(name = it.name, avatarUrl = it.avatarUrl, size = 28.dp) }
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.chat_call_banner_title), color = cs.onSurface, style = MaterialTheme.typography.titleSmall)
            room.participants?.let { count ->
                Text(
                    pluralStringResource(R.plurals.chat_call_participants, count, count),
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Button(onClick = onJoin, enabled = rememberCallsReachable()) { Text(stringResource(R.string.chat_call_join)) }
    }
}
