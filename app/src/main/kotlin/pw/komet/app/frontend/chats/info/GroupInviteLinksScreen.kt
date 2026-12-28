package pw.komet.app.frontend.chats.info

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.ApiException
import pw.komet.app.data.chats.GroupInviteLink
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.ChatQrSheet
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.startIfPossible
import pw.komet.app.ui.theme.UnboundedFontFamily

private val ListInset = 16.dp
private val ItemGap = 12.dp
private val TextGap = 4.dp
private val RefreshSize = 24.dp
private val MaxListWidth = 640.dp

private enum class InviteAction(val label: Int, val icon: Int) {
    Copy(R.string.shared_copy_link, Symbols.content_copy),
    Share(R.string.group_invite_share, Symbols.forward),
    Qr(R.string.channel_invite_show_qr, Symbols.qr_code_2),
    Revoke(R.string.group_invite_revoke, Symbols.block),
}

@Composable
internal fun GroupInviteLinksScreen(chatId: Long, name: String, avatarUrl: String?, onBack: () -> Unit) {
    val admin = LocalAccountSession.current.chatAdmin
    val allowed = rememberAdminRights(chatId)?.canManageGroupInvites == true
    if (!allowed) {
        LaunchedEffect(chatId) { onBack() }
        return
    }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val notify = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    var links by remember(chatId) { mutableStateOf<List<GroupInviteLink>?>(null) }
    var busy by remember(chatId) { mutableStateOf(true) }
    var creating by rememberSaveable(chatId) { mutableStateOf(false) }
    var title by rememberSaveable(chatId) { mutableStateOf("") }
    var revoking by remember(chatId) { mutableStateOf<GroupInviteLink?>(null) }
    var qr by remember(chatId) { mutableStateOf<GroupInviteLink?>(null) }

    suspend fun load() {
        try {
            links = admin.groupInvites(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            notify(context.getString(R.string.group_invites_load_failed))
        } finally {
            busy = false
        }
    }

    LaunchedEffect(admin, chatId) { load() }

    fun change(success: Int, update: suspend (List<GroupInviteLink>) -> List<GroupInviteLink>) {
        val current = links ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                links = update(current)
                notify(context.getString(success))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiException && e.unknownDelivery) {
                    links = null
                    notify(context.getString(R.string.group_invites_unconfirmed))
                    load()
                } else {
                    notify(context.getString(R.string.admin_action_failed))
                }
            } finally {
                busy = false
            }
        }
    }

    GroupInviteLinksContent(
        links = links,
        busy = busy,
        onBack = onBack,
        onRefresh = {
            if (!busy) {
                busy = true
                scope.launch { load() }
            }
        },
        onCreate = { creating = true },
        onAction = { invite, action ->
            when (action) {
                InviteAction.Copy -> {
                    clipboard.setText(AnnotatedString(invite.link))
                    notify(context.getString(R.string.shared_link_copied))
                }
                InviteAction.Share -> {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, invite.link)
                    if (!context.startIfPossible(Intent.createChooser(send, null))) {
                        notify(context.getString(R.string.no_app_for_action))
                    }
                }
                InviteAction.Qr -> qr = invite
                InviteAction.Revoke -> revoking = invite
            }
        },
    )
    if (creating) {
        fun dismiss() {
            creating = false
            title = ""
        }
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(R.string.group_invite_create), fontFamily = UnboundedFontFamily) },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.group_invite_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        val requested = title
                        creating = false
                        change(R.string.group_invite_created) { current ->
                            val created = admin.createGroupInvite(chatId, requested)
                            title = ""
                            listOf(created) + current.filterNot { it.id == created.id }
                        }
                    },
                ) { Text(stringResource(R.string.create_group_create)) }
            },
            dismissButton = {
                TextButton(onClick = ::dismiss) { Text(stringResource(R.string.chat_info_action_cancel)) }
            },
        )
    }
    revoking?.let { invite ->
        ConfirmCard(
            title = stringResource(R.string.group_invite_revoke),
            message = stringResource(R.string.group_invite_revoke_confirm, invite.link),
            confirmLabel = stringResource(R.string.group_invite_revoke_action),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                revoking = null
                change(R.string.group_invite_revoked) { current ->
                    admin.revokeGroupInvite(chatId, invite.id)
                    current.filterNot { it.id == invite.id }
                }
            },
            onDismiss = { revoking = null },
        )
    }
    qr?.let { ChatQrSheet(name, avatarUrl, it.link, onDismiss = { qr = null }) }
}

@Composable
private fun GroupInviteLinksContent(
    links: List<GroupInviteLink>?,
    busy: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onCreate: () -> Unit,
    onAction: (GroupInviteLink, InviteAction) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(cs.surface).safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        KometTopBar(stringResource(R.string.group_invite_links), onBack) {
            val refresh = stringResource(R.string.web_app_refresh)
            IconButton(onClick = onRefresh, enabled = !busy) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(RefreshSize))
                } else {
                    SymbolIcon(Symbols.autorenew, cs.onSurfaceVariant, Modifier.clearAndSetSemantics { contentDescription = refresh })
                }
            }
        }
        LazyColumn(
            modifier = Modifier.widthIn(max = MaxListWidth).fillMaxWidth(),
            contentPadding = PaddingValues(ListInset),
            verticalArrangement = Arrangement.spacedBy(ItemGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (links != null) {
                item {
                    Button(onClick = onCreate, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        SymbolIcon(Symbols.add, cs.onPrimary, Modifier.clearAndSetSemantics {})
                        Text(stringResource(R.string.group_invite_create), Modifier.padding(start = TextGap))
                    }
                }
            }
            when {
                links == null && !busy -> item {
                    Text(stringResource(R.string.group_invites_load_failed), color = cs.onSurfaceVariant)
                    TextButton(onClick = onRefresh) { Text(stringResource(R.string.attach_sheet_retry)) }
                }
                links?.isEmpty() == true -> item { Text(stringResource(R.string.group_invites_empty), color = cs.onSurfaceVariant) }
            }
            items(links.orEmpty(), key = { it.id }) { invite ->
                GroupInviteRow(invite, enabled = !busy, onAction = { onAction(invite, it) })
            }
        }
    }
}

@Composable
private fun GroupInviteRow(invite: GroupInviteLink, enabled: Boolean, onAction: (InviteAction) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val copy = stringResource(R.string.shared_copy_link)
    val more = stringResource(R.string.attach_sheet_more_actions)
    var expanded by remember { mutableStateOf(false) }
    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth()
                .clickable(enabled = enabled, onClickLabel = copy) { onAction(InviteAction.Copy) }
                .padding(start = ListInset, top = ItemGap, bottom = ItemGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TextGap)) {
                invite.title?.let { Text(it, style = type.titleMedium, color = cs.onSurface) }
                Text(invite.link, style = type.bodyMedium, color = cs.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                invite.joinCount?.let {
                    Text(stringResource(R.string.group_invite_joined, it), style = type.bodySmall, color = cs.onSurfaceVariant)
                }
            }
            Box {
                IconButton(onClick = { expanded = true }, enabled = enabled) {
                    SymbolIcon(Symbols.more_vert, cs.onSurfaceVariant, Modifier.clearAndSetSemantics { contentDescription = more })
                }
                DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
                    InviteAction.entries.forEach { action ->
                        val tint = if (action == InviteAction.Revoke) cs.error else cs.onSurface
                        DropdownMenuItem(
                            text = { Text(stringResource(action.label), color = tint) },
                            leadingIcon = { SymbolIcon(action.icon, tint, Modifier.clearAndSetSemantics {}) },
                            onClick = {
                                expanded = false
                                onAction(action)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 640, locale = "ru")
@Preview(widthDp = 700, heightDp = 420, fontScale = 2f)
@Preview(widthDp = 840, heightDp = 600, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun GroupInviteLinksPreview() {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
        GroupInviteLinksContent(
            links = listOf(
                GroupInviteLink(1L, "https://max.ru/join/sample-1", "Komet", 18),
                GroupInviteLink(2L, "https://max.ru/join/sample-2", null, 0),
            ),
            busy = false,
            onBack = {},
            onRefresh = {},
            onCreate = {},
            onAction = { _, _ -> },
        )
    }
}
