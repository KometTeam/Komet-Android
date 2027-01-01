package pw.komet.app.frontend.chats.info

import pw.komet.app.frontend.widgets.launchIfPossible
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.data.chats.ChatCreationRepository
import pw.komet.app.data.chats.ChatMember
import pw.komet.app.data.chats.ChatReactionSettings
import pw.komet.app.data.chats.ChatRestriction
import pw.komet.app.data.media.AvatarImage
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

private const val DescriptionLimit = 400

/**
 * Port of `chat_settings_screen.dart` for what is ported: the picture, the name and the
 * description, saved with the tick, handing the chat over, leaving, and for a group the member
 * permissions and restrictions, reactions, and for a channel confirming posts, its type and link
 * and comments. Not ported: deleting a channel from here.
 */
@Composable
fun ChatSettingsScreen(
    chatId: Long,
    channel: Boolean,
    initialTitle: String,
    initialDescription: String,
    initialAvatarUrl: String?,
    onBack: () -> Unit,
    onChanged: () -> Unit,
    onLeave: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val rights = rememberAdminRights(chatId)
    val navigator = LocalScreenNavigator.current
    var pendingRestriction by remember { mutableStateOf<ChatRestriction?>(null) }
    var transferTo by remember { mutableStateOf<Pair<ChatMember, Int>?>(null) }
    var confirmingComments by remember { mutableStateOf(false) }
    var reactions by remember { mutableStateOf<ChatReactionSettings?>(null) }
    val catalog by account.animoji.reactions.collectAsStateWithLifecycle()
    LaunchedEffect(chatId, rights?.canManageChat) {
        if (rights?.canManageChat == true && reactions == null) {
            account.animoji.ensureReactionsLoaded()
            reactions = account.chatAdmin.reactionSettings(chatId)
        }
    }

    fun setOption(option: String, enabled: Boolean) {
        if (pendingRestriction != null) return
        pendingRestriction = ChatRestriction.ConfirmBeforeSend
        scope.launch {
            if (!account.chatAdmin.setOptions(chatId, mapOf(option to enabled))) {
                showNotification(context.getString(R.string.admin_action_failed))
            }
            pendingRestriction = null
        }
    }
    val editable = rights?.canEditInfo == true

    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var description by rememberSaveable { mutableStateOf(initialDescription) }
    var savedTitle by remember { mutableStateOf(initialTitle) }
    var savedDescription by remember { mutableStateOf(initialDescription) }
    var avatarUrl by remember { mutableStateOf(initialAvatarUrl) }
    var saving by remember { mutableStateOf(false) }
    var photoBusy by remember { mutableStateOf(false) }
    val dirty = title.trim() != savedTitle || description.trim() != savedDescription
    val canSave = editable && dirty && title.isNotBlank() && !saving

    val saved = stringResource(R.string.group_settings_saved)
    val photoUpdated = stringResource(R.string.group_settings_photo_updated)
    val tooLarge = stringResource(R.string.group_settings_photo_too_large)
    val processFailed = stringResource(R.string.contact_local_photo_failed)
    val failed = stringResource(R.string.error_generic)

    fun save() {
        if (!canSave) return
        val newTitle = title.trim()
        val newDescription = description.trim()
        saving = true
        scope.launch {
            if (account.chatAdmin.updateInfo(chatId, newTitle, newDescription)) {
                savedTitle = newTitle
                savedDescription = newDescription
                title = newTitle
                description = newDescription
                showNotification(saved)
                onChanged()
            } else {
                showNotification(failed)
            }
            saving = false
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null || photoBusy) return@rememberLauncherForActivityResult
        photoBusy = true
        scope.launch {
            when (val prepared = withContext(Dispatchers.IO) { AvatarImage.prepare(context, uri) }) {
                is AvatarImage.Result.Ready ->
                    if (account.chatCreation.setPhoto(chatId, prepared.file) is ChatCreationRepository.PhotoResult.Done) {
                        avatarUrl = account.chats.meta(chatId)?.avatarUrl ?: avatarUrl
                        showNotification(photoUpdated)
                        onChanged()
                    } else {
                        showNotification(failed)
                    }
                AvatarImage.Result.TooLarge -> showNotification(tooLarge)
                AvatarImage.Result.Failed -> showNotification(processFailed)
            }
            photoBusy = false
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(
            title = stringResource(if (channel) R.string.channel_settings_title else R.string.group_settings_title),
            onBack = onBack,
            actions = {
                if (saving) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = cs.primary)
                    }
                } else if (editable) {
                    IconButton(onClick = ::save, enabled = canSave) {
                        SymbolIcon(Symbols.check, color = if (canSave) cs.primary else cs.outline)
                    }
                }
            },
        )
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp)
                .navigationBarsPadding(),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(96.dp)) {
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .clickable(enabled = editable && !photoBusy) {
                            if (!pick.launchIfPossible(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))) showNotification(context.getString(R.string.no_app_for_action))
                        },
                ) {
                    ContactAvatar(name = savedTitle, size = 96.dp, avatarUrl = avatarUrl)
                    if (photoBusy) {
                        Box(
                            modifier = Modifier.size(96.dp).background(cs.scrim.copy(alpha = 0.4f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp, color = Color.White)
                        }
                    }
                }
                if (editable) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .background(cs.primary, CircleShape)
                            .border(2.dp, cs.surface, CircleShape)
                            .padding(6.dp),
                    ) {
                        SymbolIcon(Symbols.photo_camera, color = cs.onPrimary, size = 18.dp)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Caption(stringResource(if (channel) R.string.channel_settings_name else R.string.group_settings_name))
            SettingsField(title, { title = it }, enabled = editable && !saving)
            Spacer(Modifier.height(16.dp))
            Caption(stringResource(if (channel) R.string.channel_settings_description else R.string.group_settings_description))
            SettingsField(
                value = description,
                onValueChange = { description = it.take(DescriptionLimit) },
                enabled = editable && !saving,
                minLines = 3,
            )
            Text(
                text = "${description.length}/$DescriptionLimit",
                color = cs.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.End).padding(top = 4.dp, end = 4.dp),
            )
            Spacer(Modifier.height(16.dp))
            if (channel && rights?.canManageChat == true) {
                SettingsCard {
                    SettingsToggleTile(
                        icon = Symbols.error,
                        label = stringResource(R.string.channel_confirm_posting),
                        value = ChatRestriction.ConfirmBeforeSend.option in rights.options,
                        enabled = pendingRestriction == null,
                        onChanged = { enabled -> setOption(ChatRestriction.ConfirmBeforeSend.option, enabled) },
                    )
                }
                Text(
                    stringResource(R.string.channel_confirm_posting_hint),
                    color = cs.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 16.dp),
                )
            }
            if (!channel && rights?.canManageGroupInvites == true) {
                SettingsCard {
                    SettingsNavTile(
                        icon = Symbols.link,
                        label = stringResource(R.string.group_invite_links),
                        isLast = true,
                        onTap = {
                            navigator?.push("GroupInviteLinks") {
                                GroupInviteLinksScreen(chatId, savedTitle, avatarUrl, onBack = { navigator.popWhenReady("GroupInviteLinks") })
                            }
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            if (channel && rights != null && (rights.link != null || rights.isAdmin)) {
                SettingsCard {
                    SettingsNavTile(
                        icon = Symbols.campaign,
                        label = stringResource(R.string.channel_type_title),
                        isLast = true,
                        trailing = {
                            Text(
                                stringResource(if (rights.isPublic) R.string.channel_type_public else R.string.channel_type_private),
                                color = cs.onSurfaceVariant,
                                fontSize = 14.sp,
                            )
                        },
                        onTap = { navigator?.push("ChannelLink") { ChannelLinkScreen(chatId, onBack = { navigator.pop() }) } },
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            if (rights?.canManageChat == true) {
                SettingsCard {
                    SettingsNavTile(
                        icon = Symbols.add_reaction,
                        label = stringResource(R.string.reactions_title),
                        isLast = !channel,
                        trailing = reactionsSummary(reactions, catalog.emojis)?.let { summary ->
                            { Text(summary, color = cs.onSurfaceVariant, fontSize = 14.sp) }
                        },
                        onTap = {
                            navigator?.push("ReactionSettings") {
                                ReactionSettingsScreen(chatId, onBack = { navigator.pop() }, onSaved = { reactions = it })
                            }
                        },
                    )
                    if (channel) {
                        SettingsDivider()
                        SettingsToggleTile(
                            icon = Symbols.chat,
                            label = stringResource(R.string.channel_comments),
                            value = "COMMENTS" in rights.options,
                            enabled = pendingRestriction == null,
                            onChanged = { on -> if (on) confirmingComments = true else setOption("COMMENTS", false) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (rights?.isOwner == true) {
                SettingsPillRow(Symbols.crown, stringResource(R.string.ownership_transfer), cs.onSurface) {
                    val target = navigator ?: return@SettingsPillRow
                    target.push("MemberPicker") {
                        val pickerIndex = remember { target.depth - 1 }
                        MemberPickerScreen(
                            chatId = chatId,
                            title = stringResource(R.string.ownership_pick_title),
                            emptyLabel = stringResource(R.string.ownership_pick_empty),
                            include = { it.id != rights.myId },
                            onBack = { target.pop() },
                        ) { member -> transferTo = member to pickerIndex }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.surfaceContainerHigh)
                    .clickable(onClick = onLeave)
                    .padding(horizontal = 20.dp, vertical = 17.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SymbolIcon(Symbols.logout, color = cs.error, size = 22.dp)
                Spacer(Modifier.width(16.dp))
                Text(
                    text = stringResource(
                        if (channel) R.string.chat_info_leave_channel_title else R.string.group_settings_leave,
                    ),
                    color = cs.error,
                    fontSize = 16.sp,
                )
            }
            if (!channel && rights?.canManageChat == true) {
                Spacer(Modifier.height(12.dp))
                SettingsPillRow(Symbols.verified_user, stringResource(R.string.member_permissions_title), cs.onSurface, chevron = true) {
                    navigator?.push("MemberPermissions") { MemberPermissionsScreen(chatId, onBack = { navigator.pop() }) }
                }
            }
            if (!channel && rights?.isOwner == true) {
                Spacer(Modifier.height(20.dp))
                Caption(stringResource(R.string.group_restrictions_title))
                SettingsCard {
                    ChatRestriction.group.forEachIndexed { index, restriction ->
                        if (index > 0) SettingsDivider()
                        SettingsToggleTile(
                            icon = when (restriction) {
                                ChatRestriction.ForwardDisabled -> Symbols.block
                                ChatRestriction.ConfirmBeforeSend -> Symbols.task_alt
                            },
                            label = stringResource(
                                when (restriction) {
                                    ChatRestriction.ForwardDisabled -> R.string.group_restriction_forward
                                    ChatRestriction.ConfirmBeforeSend -> R.string.group_restriction_confirm_send
                                },
                            ),
                            subtitle = stringResource(
                                when (restriction) {
                                    ChatRestriction.ForwardDisabled -> R.string.group_restriction_forward_hint
                                    ChatRestriction.ConfirmBeforeSend -> R.string.group_restriction_confirm_send_hint
                                },
                            ),
                            value = restriction.option in rights.options,
                            enabled = pendingRestriction == null,
                            onChanged = { enabled ->
                                pendingRestriction = restriction
                                scope.launch {
                                    if (!account.chatAdmin.setOptions(chatId, mapOf(restriction.option to enabled))) {
                                        showNotification(context.getString(R.string.admin_action_failed))
                                    }
                                    pendingRestriction = null
                                }
                            },
                        )
                    }
                }
            }
        }
    }
    if (confirmingComments) {
        ConfirmCard(
            title = stringResource(R.string.channel_comments_enable_title),
            message = stringResource(R.string.channel_comments_enable_message),
            confirmLabel = stringResource(R.string.channel_comments_enable),
            cancelLabel = stringResource(R.string.channel_comments_keep_off),
            destructive = false,
            onConfirm = {
                confirmingComments = false
                setOption("COMMENTS", true)
            },
            onDismiss = { confirmingComments = false },
        )
    }
    transferTo?.let { (member, pickerIndex) ->
        val transferred = stringResource(R.string.ownership_transferred)
        OwnershipConfirm(member.name, onDismiss = { transferTo = null }) {
            transferTo = null
            scope.launch {
                if (account.chatAdmin.transferOwnership(chatId, member.id)) {
                    showNotification(transferred)
                    navigator?.dismissFrom(pickerIndex)
                } else {
                    showNotification(context.getString(R.string.admin_action_failed))
                }
            }
        }
    }
}

@Composable
private fun SettingsPillRow(icon: Int, label: String, color: Color, chevron: Boolean = false, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cs.surfaceContainerHigh)
            .clickable(onClick = onTap)
            .padding(horizontal = 20.dp, vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(icon, color = if (chevron) cs.onSurfaceVariant else color, size = 22.dp)
        Spacer(Modifier.width(16.dp))
        Text(label, color = color, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (chevron) SymbolIcon(Symbols.chevron_right, color = cs.outline, size = 20.dp)
    }
}

@Composable
private fun Caption(text: String) {
    Text(
        text = text.uppercase(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
        fontWeight = FontWeight.W600,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    minLines: Int = 1,
) {
    val cs = MaterialTheme.colorScheme
    TextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        minLines = minLines,
        maxLines = if (minLines == 1) 1 else 6,
        singleLine = minLines == 1,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
        shape = RoundedCornerShape(14.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHigh,
            unfocusedContainerColor = cs.surfaceContainerHigh,
            disabledContainerColor = cs.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
