package pw.komet.app.frontend.chats.info

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.chats.AdminRight
import pw.komet.app.data.chats.AdminRights
import pw.komet.app.data.chats.ChatAdminRights
import pw.komet.app.data.chats.ChatMember
import pw.komet.app.data.chats.MemberPermission
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.LocalContactsRevision
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

@Composable
internal fun rememberAdminRights(chatId: Long): ChatAdminRights? {
    val account = LocalAccountSession.current
    val flow = remember(chatId) { account.chatAdmin.rightsFlow(chatId) }
    return flow.collectAsState(initial = account.chatAdmin.rightsOf(chatId)).value
}

@Composable
internal fun AdminScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding()) {
        KometTopBar(title = title, onBack = onBack, actions = actions)
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)
                .navigationBarsPadding(),
            content = content,
        )
    }
}

/** A person's name and picture: the account's own profile, else what the contacts know. */
@Composable
internal fun personOf(userId: Long): Pair<String, String?> {
    val account = LocalAccountSession.current
    LocalContactsRevision.current.value
    val me by account.profile.profile.collectAsState()
    if (userId == account.accountId) me?.let { return it.fullName to it.avatarUrl }
    val ref = account.contacts.get(userId)
    return (ref?.name ?: stringResource(R.string.user_placeholder_name, userId)) to ref?.avatarUrl
}

@Composable
internal fun MemberRow(name: String, avatarUrl: String?, subtitle: String?, chevron: Boolean, onTap: (() -> Unit)?) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = onTap != null) { onTap?.invoke() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(name, size = 44.dp, avatarUrl = avatarUrl)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W500, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = cs.onSurfaceVariant, fontSize = 13.sp)
        }
        if (chevron) SymbolIcon(Symbols.chevron_right, color = cs.outline, size = 20.dp)
    }
}

@Composable
internal fun ActionRow(icon: Int, label: String, color: androidx.compose.ui.graphics.Color, enabled: Boolean = true, onTap: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onTap)
            .padding(horizontal = 20.dp, vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(icon, color = color, size = 22.dp)
        Spacer(Modifier.width(16.dp))
        Text(label, color = color, fontSize = 16.sp, fontWeight = FontWeight.W500)
    }
}

/**
 * Port of `admins_screen.dart`: the owner, then the admins, each with their role; one the
 * account may manage opens their rights, anyone else their profile is not opened (deviation:
 * the original opens it). "Add admin" picks a member and opens the rights to appoint them.
 */
@Composable
fun AdminsScreen(chatId: Long, onBack: () -> Unit) {
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val cs = MaterialTheme.colorScheme
    val rights = rememberAdminRights(chatId) ?: return
    val ids = rights.adminIds
    LaunchedEffect(ids) { account.contacts.resolve(ids.toSet()) }

    fun openRights(userId: Long, appointing: Boolean, after: () -> Unit) {
        navigator?.push("AdminRights") {
            AdminRightsScreen(chatId, userId, appointing, onBack = { navigator.pop() }, onDone = after)
        }
    }

    AdminScaffold(stringResource(R.string.admins_title), onBack) {
        SettingsCard {
            if (rights.canManageAdmins) {
                ActionRow(Symbols.person_add, stringResource(R.string.admins_add), cs.primary) {
                    val target = navigator ?: return@ActionRow
                    target.push("MemberPicker") {
                        val pickerIndex = remember { target.depth - 1 }
                        MemberPickerScreen(
                            chatId = chatId,
                            title = stringResource(if (rights.isChannel) R.string.channel_pick_admin_title else R.string.group_pick_admin_title),
                            emptyLabel = stringResource(R.string.admins_pick_empty),
                            include = { it.id != rights.myId && !rights.isAdmin(it.id) },
                            onBack = { target.pop() },
                        ) { member -> openRights(member.id, appointing = true) { target.dismissFrom(pickerIndex) } }
                    }
                }
                if (ids.isNotEmpty()) SettingsDivider()
            }
            ids.forEachIndexed { index, id ->
                if (index > 0) SettingsDivider()
                val (name, avatar) = personOf(id)
                val role = stringResource(if (rights.isOwner(id)) R.string.chat_info_role_owner else R.string.chat_info_role_admin)
                val editable = rights.canEditAdmin(id)
                MemberRow(
                    name = name,
                    avatarUrl = avatar,
                    subtitle = if (id == rights.myId) stringResource(R.string.admin_role_you, role) else role,
                    chevron = editable,
                    onTap = if (editable) {
                        { openRights(id, appointing = false) { navigator?.pop() } }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/**
 * Port of `admin_rights_screen.dart`: the person, the rights in the original's groups, and save;
 * an admin may hand on only what he holds, and in a group where everyone may pin, pinning is
 * shown on and fixed. Editing an existing admin adds removing them and, for the owner, handing
 * the chat over.
 */
@Composable
fun AdminRightsScreen(chatId: Long, userId: Long, appointing: Boolean, onBack: () -> Unit, onDone: () -> Unit) {
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val state = rememberAdminRights(chatId) ?: return
    val channel = state.isChannel
    val initial = remember {
        if (appointing) {
            AdminRights.layoutOf(channel).flatten().filterNot(state::canGrant)
                .fold(AdminRights.appointDefaults(channel)) { rights, right -> rights.with(right, false) }
        } else {
            state.rightsOf(userId)
        }
    }
    var rights by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var confirmingRemove by remember { mutableStateOf(false) }
    var confirmingTransfer by remember { mutableStateOf(false) }
    val (name, avatar) = personOf(userId)
    val failed = stringResource(R.string.admin_action_failed)
    val appointed = stringResource(R.string.admin_appointed)
    val saved = stringResource(R.string.admin_saved)
    val removed = stringResource(R.string.admin_removed)
    val transferred = stringResource(R.string.ownership_transferred)
    val canSave = !busy && !rights.isEmptyFor(channel) && (appointing || rights != initial)

    fun lockedOn(right: AdminRight) = !channel && right == AdminRight.PinMessages && MemberPermission.PinMessages.allowedIn(state.options)

    fun run(done: String, action: suspend () -> Boolean, after: () -> Unit = onDone) {
        if (busy) return
        busy = true
        scope.launch {
            val ok = action()
            busy = false
            showNotification(if (ok) done else failed)
            if (ok) after()
        }
    }

    AdminScaffold(stringResource(if (appointing) R.string.admin_appoint_title else R.string.admin_edit_title), onBack) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ContactAvatar(name, size = 88.dp, avatarUrl = avatar)
            Spacer(Modifier.height(12.dp))
            Text(name, color = cs.onSurface, fontSize = 18.sp, fontWeight = FontWeight.W600, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(20.dp))
        AdminRights.layoutOf(channel).forEach { group ->
            SettingsCard {
                group.forEachIndexed { index, right ->
                    if (index > 0) SettingsDivider()
                    SettingsToggleTile(
                        icon = iconOf(right),
                        label = stringResource(labelOf(right, channel)),
                        subtitle = hintOf(right)?.let { stringResource(it) },
                        value = rights.has(right) || lockedOn(right),
                        enabled = !busy && !lockedOn(right) && state.canGrant(right),
                        onChanged = { rights = rights.with(right, it) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(if (canSave) cs.primary else cs.primary.copy(alpha = 0.4f))
                .clickable(enabled = canSave) {
                    val chosen = rights
                    run(if (appointing) appointed else saved, { account.chatAdmin.setAdmin(chatId, userId, chosen) })
                },
            contentAlignment = Alignment.Center,
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(22.dp), color = cs.onPrimary, strokeWidth = 2.dp)
            } else {
                Text(
                    stringResource(if (appointing) R.string.admin_appoint_action else R.string.admin_save),
                    color = cs.onPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.W600,
                )
            }
        }
        if (!appointing) {
            Spacer(Modifier.height(20.dp))
            SettingsCard {
                if (state.isOwner) {
                    ActionRow(Symbols.crown, stringResource(R.string.ownership_transfer), cs.primary, enabled = !busy) { confirmingTransfer = true }
                    SettingsDivider()
                }
                ActionRow(Symbols.person_remove, stringResource(R.string.admin_remove), cs.error, enabled = !busy) { confirmingRemove = true }
            }
        }
    }

    if (confirmingRemove) {
        ConfirmCard(
            title = stringResource(R.string.admin_remove),
            message = stringResource(R.string.admin_remove_confirm, name),
            confirmLabel = stringResource(R.string.admin_remove_action),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                confirmingRemove = false
                run(removed, { account.chatAdmin.removeAdmin(chatId, userId) })
            },
            onDismiss = { confirmingRemove = false },
        )
    }
    if (confirmingTransfer) {
        OwnershipConfirm(name, onDismiss = { confirmingTransfer = false }) {
            confirmingTransfer = false
            run(transferred, { account.chatAdmin.transferOwnership(chatId, userId) }) { navigator?.pop() }
        }
    }
}

@Composable
internal fun OwnershipConfirm(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    ConfirmCard(
        title = stringResource(R.string.ownership_transfer),
        message = stringResource(R.string.ownership_transfer_confirm, name),
        confirmLabel = stringResource(R.string.ownership_transfer_action),
        cancelLabel = stringResource(R.string.chat_info_action_cancel),
        destructive = true,
        onConfirm = { onConfirm() },
        onDismiss = onDismiss,
    )
}

/**
 * Port of `member_picker_screen.dart`: the chat's members, CHAT_MEMBERS 50 at a time as the end
 * comes into view, narrowed by [include] and by the search field. Deviation: the search filters
 * the members already loaded instead of asking the server.
 */
@Composable
fun MemberPickerScreen(
    chatId: Long,
    title: String,
    emptyLabel: String,
    include: (ChatMember) -> Boolean,
    onBack: () -> Unit,
    onPick: (ChatMember) -> Unit,
) {
    val account = LocalAccountSession.current
    val cs = MaterialTheme.colorScheme
    val members = remember { mutableStateListOf<ChatMember>() }
    var marker by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reachedEnd by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    suspend fun loadMore() {
        if (loading || reachedEnd) return
        loading = true
        val page = account.members.page(chatId, marker)
        loading = false
        if (page == null) return
        val known = members.mapTo(HashSet()) { it.id }
        val fresh = page.members.filter { it.id !in known }
        members.addAll(fresh)
        if (fresh.isEmpty() || page.marker == marker) reachedEnd = true
        marker = page.marker
    }

    val nearEnd by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= listState.layoutInfo.totalItemsCount - 5 } ?: true } }
    LaunchedEffect(Unit) { snapshotFlow { nearEnd }.collect { if (it) loadMore() } }
    val shown = members.filter(include).filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = title, onBack = onBack)
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
            cursorBrush = SolidColor(cs.primary),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(cs.surfaceContainerHigh)
                .padding(horizontal = 18.dp, vertical = 13.dp),
            decorationBox = { field ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SymbolIcon(Symbols.search, color = cs.onSurfaceVariant, size = 20.dp)
                    Spacer(Modifier.width(10.dp))
                    Box {
                        if (query.isEmpty()) Text(stringResource(R.string.members_search_hint), color = cs.onSurfaceVariant, fontSize = 16.sp)
                        field()
                    }
                }
            },
        )
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(shown, key = { it.id }) { member ->
                MemberRow(member.name, member.avatarUrl, subtitle = null, chevron = false) { onPick(member) }
            }
            if (loading) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp), color = cs.primary, strokeWidth = 2.5.dp)
                    }
                }
            } else if (shown.isEmpty() && reachedEnd) {
                item(key = "empty") {
                    Text(
                        emptyLabel,
                        color = cs.onSurfaceVariant,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
            }
        }
    }
}

/** Port of `member_permissions_screen.dart`: one switch per chat option a plain member is bound by. */
@Composable
fun MemberPermissionsScreen(chatId: Long, onBack: () -> Unit) {
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val rights = rememberAdminRights(chatId) ?: return
    var pending by remember { mutableStateOf<MemberPermission?>(null) }
    val failed = stringResource(R.string.admin_action_failed)
    AdminScaffold(stringResource(R.string.member_permissions_title), onBack) {
        SettingsCard {
            MemberPermission.entries.forEachIndexed { index, permission ->
                if (index > 0) SettingsDivider()
                SettingsToggleTile(
                    icon = when (permission) {
                        MemberPermission.EditInfo -> Symbols.auto_fix_high
                        MemberPermission.AddMembers -> Symbols.group_add
                        MemberPermission.PinMessages -> Symbols.push_pin
                        MemberPermission.InviteByLink -> Symbols.link
                        MemberPermission.Call -> Symbols.call
                    },
                    label = stringResource(
                        when (permission) {
                            MemberPermission.EditInfo -> R.string.member_permission_edit_info
                            MemberPermission.AddMembers -> R.string.member_permission_add_members
                            MemberPermission.PinMessages -> R.string.member_permission_pin
                            MemberPermission.InviteByLink -> R.string.member_permission_invite
                            MemberPermission.Call -> R.string.member_permission_call
                        },
                    ),
                    value = permission.allowedIn(rights.options),
                    enabled = pending == null,
                    onChanged = { allowed ->
                        pending = permission
                        scope.launch {
                            if (!account.chatAdmin.setOptions(chatId, permission.optionFor(allowed))) showNotification(failed)
                            pending = null
                        }
                    },
                )
            }
        }
    }
}

private fun iconOf(right: AdminRight): Int = when (right) {
    AdminRight.EditInfo -> Symbols.edit
    AdminRight.CreatePosts -> Symbols.post_add
    AdminRight.EditPosts -> Symbols.edit_note
    AdminRight.DeletePosts, AdminRight.DeleteMessages -> Symbols.delete
    AdminRight.PinMessages -> Symbols.push_pin
    AdminRight.ManageFollowers, AdminRight.ManageMembers -> Symbols.group_add
    AdminRight.EditLink -> Symbols.link
    AdminRight.ViewStats -> Symbols.monitoring
    AdminRight.ManageAdmins -> Symbols.shield_person
}

private fun labelOf(right: AdminRight, channel: Boolean): Int = when (right) {
    AdminRight.EditInfo -> if (channel) R.string.channel_right_edit_channel else R.string.group_right_edit_info
    AdminRight.CreatePosts -> R.string.channel_right_create_posts
    AdminRight.EditPosts -> R.string.channel_right_edit_posts
    AdminRight.DeletePosts -> R.string.channel_right_delete_posts
    AdminRight.DeleteMessages -> R.string.group_right_delete_messages
    AdminRight.PinMessages -> if (channel) R.string.channel_right_pin_posts else R.string.group_right_pin_messages
    AdminRight.ManageFollowers -> R.string.channel_right_manage_followers
    AdminRight.ManageMembers -> R.string.group_right_manage_members
    AdminRight.EditLink -> R.string.group_right_edit_link
    AdminRight.ViewStats -> R.string.channel_right_view_stats
    AdminRight.ManageAdmins -> R.string.admin_right_manage_admins
}

private fun hintOf(right: AdminRight): Int? = when (right) {
    AdminRight.EditInfo -> R.string.admin_right_edit_info_hint
    AdminRight.ManageAdmins -> R.string.admin_right_manage_admins_hint
    else -> null
}
