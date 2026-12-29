package pw.komet.app.frontend.calls

import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.data.calls.CallStatus
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.calls.call.rememberCallsReachable
import pw.komet.app.frontend.calls.call.rememberStartCall
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.EmptyState
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.LoadingState
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.formatCallDate
import pw.komet.app.ui.theme.UnboundedFontFamily

@Composable
fun CallsScreen(bottomContentPadding: Dp, onBack: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val startCall = rememberStartCall()
    val startVideo = rememberStartCall(video = true)
    val reachable = rememberCallsReachable()
    val viewModel = viewModel { CallsViewModel(account) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val notPorted = stringResource(R.string.feature_not_ported)
    val deleteFailed = stringResource(R.string.calls_delete_failed)
    val clearFailed = stringResource(R.string.calls_clear_history_failed)

    fun editHistory(failure: String, edit: suspend () -> Boolean) {
        account.scope.launch {
            if (!edit()) withContext(Dispatchers.Main.immediate) { showNotification(failure) }
        }
    }

    val calls = state.calls
    val visible = remember(calls, selectedTab) {
        if (selectedTab == 0) calls else calls.filter { it.entry.status == CallStatus.Missed }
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
                modifier = Modifier.weight(1f).padding(start = if (onBack != null) 4.dp else 20.dp, top = 16.dp, bottom = 8.dp),
                color = cs.onSurface,
                fontSize = 24.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
            )
            if (calls.isNotEmpty()) {
                CallHistoryMenu(Modifier.padding(end = 4.dp, top = 8.dp)) {
                    editHistory(clearFailed) { account.calls.clearHistory() }
                }
            }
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
            visible.isEmpty() -> EmptyState(
                text = stringResource(if (selectedTab == 0) R.string.calls_empty else R.string.calls_empty_missed),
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
                        onDelete = { editHistory(deleteFailed) { account.calls.delete(item.entry) } },
                        onCallBack = { startCall?.invoke(item.entry.peerId) ?: showNotification(notPorted) },
                        onVideoCall = startVideo?.let { start -> { start(item.entry.peerId) } },
                        callEnabled = reachable,
                    )
                }
            }
        }
    }
}

@Composable
private fun CallHistoryMenu(modifier: Modifier = Modifier, onClear: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        CallMenuButton { expanded = true }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = cs.surfaceContainerHigh,
            shape = MaterialTheme.shapes.large,
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.calls_clear_history), color = cs.error) },
                leadingIcon = { SymbolIcon(Symbols.delete, color = cs.error) },
                onClick = {
                    expanded = false
                    confirm = true
                },
            )
        }
    }
    if (confirm) {
        ConfirmCard(
            title = stringResource(R.string.calls_clear_history_title),
            message = stringResource(R.string.calls_clear_history_body),
            confirmLabel = stringResource(R.string.chat_info_clear_history_confirm),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                confirm = false
                onClear()
            },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun CallMenuButton(onClick: () -> Unit) {
    val more = stringResource(R.string.attach_sheet_more_actions)
    IconButton(onClick = onClick) {
        SymbolIcon(
            Symbols.more_vert,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics { contentDescription = more },
        )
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CallItem(
    item: CallListItem,
    modifier: Modifier = Modifier,
    onDelete: () -> Unit,
    onCallBack: () -> Unit,
    onVideoCall: (() -> Unit)?,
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
    var menuOpen by remember(call.historyIds) { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { if (callEnabled) onCallBack() else menuOpen = true },
                onLongClickLabel = stringResource(R.string.attach_sheet_more_actions),
                onLongClick = { menuOpen = true },
                hapticFeedbackEnabled = Haptics.enabled,
            )
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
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
            CallMenuButton { menuOpen = true }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = cs.surfaceContainerHigh,
                shape = MaterialTheme.shapes.large,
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
                    if (onVideoCall != null) DropdownMenuItem(
                        text = { Text(stringResource(R.string.preview_call_video)) },
                        leadingIcon = { SymbolIcon(Symbols.videocam, color = LocalContentColor.current, size = 20.dp) },
                        onClick = { menuOpen = false; onVideoCall() },
                        enabled = callEnabled,
                    )
                }
            }
        }
    }
}
