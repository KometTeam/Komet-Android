package pw.komet.app.frontend.calls

import pw.komet.app.frontend.calls.call.rememberCallsReachable
import pw.komet.app.frontend.calls.call.rememberStartCall
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pw.komet.app.R
import pw.komet.app.data.calls.CallStatus
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.EmptyState
import pw.komet.app.frontend.widgets.LoadingState
import pw.komet.app.ui.format.formatCallDate
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
fun CallsScreen(bottomContentPadding: Dp, onBack: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val startCall = rememberStartCall()
    val reachable = rememberCallsReachable()
    val viewModel = viewModel { CallsViewModel(account) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) }
    val notPorted = stringResource(R.string.feature_not_ported)

    var deleted by remember { mutableStateOf(emptySet<String>()) }
    val calls = state.calls
    val visible = remember(calls, selectedTab, deleted) {
        if (selectedTab == 0 && deleted.isEmpty()) calls else calls.filter { item ->
            item.entry.id !in deleted && (selectedTab == 0 || item.entry.status == CallStatus.Missed)
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) {
                    SymbolIcon(Symbols.arrow_back, color = cs.onSurface)
                }
            }
            Text(
                text = stringResource(R.string.calls_title),
                modifier = Modifier.padding(start = if (onBack != null) 4.dp else 20.dp, top = 16.dp, end = 20.dp, bottom = 8.dp),
                color = cs.onSurface,
                fontSize = 24.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showNotification(notPorted) }
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(Symbols.link, color = cs.primary, size = 24.dp)
            Spacer(Modifier.width(16.dp))
            Text(
                text = stringResource(R.string.calls_create_group_call),
                color = cs.primary,
                fontSize = 16.sp,
                fontWeight = FontWeight.W500,
            )
        }
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TabPill(stringResource(R.string.calls_filter_all), selectedTab == 0) { selectedTab = 0 }
            TabPill(stringResource(R.string.calls_filter_missed), selectedTab == 1) { selectedTab = 1 }
        }

        when {
            state.loading -> LoadingState(Modifier.weight(1f).fillMaxWidth())
            state.calls.isEmpty() -> EmptyState(
                text = stringResource(R.string.calls_empty),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomContentPadding),
            ) {
                items(visible, key = { it.entry.id }) { item ->
                    CallItem(
                        item = item,
                        modifier = Modifier.animateItem(
                            fadeInSpec = tween(260, easing = EaseOutCubic),
                            placementSpec = tween(260, easing = EaseOutCubic),
                            fadeOutSpec = tween(260, easing = EaseOutCubic),
                        ),
                        onDelete = { deleted += item.entry.id },
                        onCallBack = { startCall?.invoke(item.entry.peerId) ?: showNotification(notPorted) },
                        callEnabled = reachable,
                    )
                }
            }
        }
    }
}

@Composable
private fun TabPill(label: String, selected: Boolean, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val underline = if (selected) cs.primary else Color.Transparent
    Text(
        text = label,
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTap,
            )
            .drawBehind {
                val stroke = 2.dp.toPx()
                val y = size.height - stroke / 2
                drawLine(underline, Offset(0f, y), Offset(size.width, y), stroke)
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        color = if (selected) cs.primary else cs.onSurfaceVariant,
        fontSize = 16.sp,
        fontWeight = FontWeight.W500,
    )
}

@Composable
private fun CallItem(
    item: CallListItem,
    modifier: Modifier = Modifier,
    onDelete: () -> Unit,
    onCallBack: () -> Unit,
    callEnabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val call = item.entry
    val isGroup = call.isGroup || item.peer == null
    val isMissed = call.status == CallStatus.Missed
    val statusIcon = when (call.status) {
        CallStatus.Missed -> Symbols.phone_missed
        CallStatus.Canceled -> Symbols.phone_disabled
        CallStatus.Outgoing -> Symbols.call_made
        CallStatus.Incoming -> Symbols.call_received
    }
    val statusText = stringResource(
        when (call.status) {
            CallStatus.Missed -> R.string.call_status_missed
            CallStatus.Canceled -> R.string.call_status_canceled
            CallStatus.Outgoing -> R.string.call_status_outgoing
            CallStatus.Incoming -> R.string.call_status_incoming
        },
    )
    val name = if (isGroup) stringResource(R.string.call_link_group_call) else item.peer!!.name
    val displayName = if (call.count > 1) "$name (${call.count})" else name

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = callEnabled, onClick = onCallBack)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isGroup) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(cs.primaryContainer, CircleShape)
                    .border(1.dp, cs.primary.copy(alpha = 0.1f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.groups, color = cs.onPrimaryContainer, size = 26.dp)
            }
        } else {
            ContactAvatar(name, avatarUrl = item.peer?.avatarUrl)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = displayName,
                color = if (isMissed) cs.error else cs.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.W500,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymbolIcon(statusIcon, color = cs.onSurfaceVariant, size = 14.dp)
                Spacer(Modifier.width(4.dp))
                Text(
                    text = statusText,
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = formatCallDate(call.timeMillis),
            color = cs.onSurfaceVariant.copy(alpha = 0.7f),
            fontSize = 12.sp,
        )
        Spacer(Modifier.width(4.dp))
        Box {
            var menuOpen by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { menuOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(Symbols.more_vert, color = cs.onSurfaceVariant, size = 20.dp)
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_actions_delete), color = cs.error) },
                    leadingIcon = { SymbolIcon(Symbols.delete, color = cs.error, size = 20.dp) },
                    onClick = { menuOpen = false; onDelete() },
                )
                if (!isGroup) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.calls_call_back), color = cs.onSurface) },
                        leadingIcon = { SymbolIcon(Symbols.call, color = cs.onSurface, size = 20.dp) },
                        onClick = { menuOpen = false; onCallBack() },
                        enabled = callEnabled,
                    )
                }
            }
        }
    }
}
