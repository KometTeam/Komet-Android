package pw.komet.app.frontend.chats.info

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.ApiException
import pw.komet.app.backend.text
import pw.komet.app.frontend.widgets.AnimojiGlyph
import pw.komet.app.data.chats.ChannelLinkChange
import pw.komet.app.data.chats.ChannelNameCheck
import pw.komet.app.data.chats.ChatMember
import pw.komet.app.data.chats.ChatReactionSettings
import pw.komet.app.data.chats.PublicChannelEligibility
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.ForwardPickerScreen
import pw.komet.app.frontend.chats.create.AddMembersSheet
import pw.komet.app.frontend.links.rememberMaxLinkOpener
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.ChatQrSheet
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.openExternalUrl

@Composable
internal fun SectionCaption(text: String) {
    Text(
        text = text.uppercase(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
        fontWeight = FontWeight.W600,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
}

/** The summary the settings row shows, the original's `_reactionsSummary`. */
@Composable
internal fun reactionsSummary(settings: ChatReactionSettings?, catalog: List<String>): String? {
    settings ?: return null
    if (!settings.isActive) return stringResource(R.string.reactions_summary_off)
    if (!settings.restricted) return stringResource(R.string.reactions_summary_all)
    if (catalog.isEmpty()) return null
    return stringResource(R.string.reactions_summary_count, settings.allowedOf(catalog).size, catalog.size)
}

/**
 * Port of `reaction_settings_screen.dart`: reactions on or off, how many different ones a message
 * may carry, and which are allowed — shown as the allowed ones, every one while editing. Nothing
 * is sent before the tick. Deviation: the reactions are drawn as their emoji, not the server's
 * animated pictures.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReactionSettingsScreen(chatId: Long, onBack: () -> Unit, onSaved: (ChatReactionSettings) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val catalog by account.animoji.animojis.collectAsState()
    val emojis = catalog.map { it.emoji }
    var server by remember { mutableStateOf<ChatReactionSettings?>(null) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var draftActive by remember { mutableStateOf<Boolean?>(null) }
    var draftCount by remember { mutableStateOf<Int?>(null) }
    var draftAllowed by remember { mutableStateOf<Set<String>?>(null) }
    val saved = stringResource(R.string.group_settings_saved)
    val failed = stringResource(R.string.admin_action_failed)
    val noneAllowed = stringResource(R.string.reactions_none_allowed)

    suspend fun load() {
        loading = true
        account.animoji.ensureLoaded()
        server = account.chatAdmin.reactionSettings(chatId)
        loading = false
    }
    LaunchedEffect(chatId) { load() }

    val current = server
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(
            title = stringResource(R.string.reactions_title),
            onBack = onBack,
            actions = {
                if (saving) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = cs.primary)
                    }
                } else if (current != null) {
                    val active = draftActive ?: current.isActive
                    val count = draftCount ?: current.count
                    val allowed = draftAllowed
                    val dirty = active != current.isActive || count != current.count ||
                        (allowed != null && allowed != current.allowedOf(emojis))
                    IconButton(
                        enabled = dirty,
                        onClick = {
                            if (active && allowed != null && allowed.isEmpty()) {
                                showNotification(noneAllowed)
                                return@IconButton
                            }
                            val forbidden = when {
                                allowed != null -> ChatReactionSettings.forbiddenOf(emojis, allowed)
                                !current.included -> current.reactionIds
                                else -> ChatReactionSettings.forbiddenOf(emojis, current.allowedOf(emojis))
                            }
                            saving = true
                            scope.launch {
                                val answer = account.chatAdmin.setReactions(chatId, active, count, forbidden)
                                saving = false
                                if (answer == null) {
                                    showNotification(failed)
                                } else {
                                    server = answer
                                    editing = false
                                    draftActive = null
                                    draftCount = null
                                    draftAllowed = null
                                    onSaved(answer)
                                    showNotification(saved)
                                }
                            }
                        },
                    ) {
                        SymbolIcon(Symbols.check, color = if (dirty) cs.primary else cs.outline)
                    }
                }
            },
        )
        if (current == null) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp, color = cs.primary)
                } else {
                    Text(
                        stringResource(R.string.reactions_load_failed),
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.clickable { scope.launch { load() } },
                    )
                }
            }
            return@Column
        }
        val active = draftActive ?: current.isActive
        val count = draftCount ?: current.count
        val allowed = draftAllowed ?: current.allowedOf(emojis)
        val restricted = draftAllowed?.let { it.size < emojis.size } ?: current.restricted
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        ) {
            SettingsCard {
                SettingsToggleTile(
                    icon = Symbols.add_reaction,
                    label = stringResource(R.string.reactions_enable),
                    value = active,
                    enabled = !saving,
                    onChanged = { draftActive = it },
                )
            }
            if (active) {
                Spacer(Modifier.height(20.dp))
                SectionCaption(stringResource(R.string.reactions_count_header))
                SettingsCard {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("1", color = cs.onSurfaceVariant)
                            Text(
                                pluralStringResource(R.plurals.reactions_count_value, count, count),
                                color = cs.onSurface,
                                fontSize = 15.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f),
                            )
                            Text("${ChatReactionSettings.MAX_COUNT}", color = cs.onSurfaceVariant)
                        }
                        Slider(
                            value = count.toFloat(),
                            onValueChange = { draftCount = it.roundToInt() },
                            valueRange = 1f..ChatReactionSettings.MAX_COUNT.toFloat(),
                            steps = ChatReactionSettings.MAX_COUNT - 2,
                            enabled = !saving,
                        )
                    }
                }
                if (catalog.isNotEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionCaption(stringResource(R.string.reactions_allowed_header)) }
                        Text(
                            stringResource(if (editing) R.string.reactions_done else R.string.reactions_edit),
                            color = cs.primary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.W600,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !saving) {
                                    if (draftAllowed == null) draftAllowed = current.allowedOf(emojis)
                                    editing = !editing
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    SettingsCard {
                        FlowRow(Modifier.padding(12.dp)) {
                            catalog.filter { editing || it.emoji in allowed }.forEach { animoji ->
                                val dimmed = animoji.emoji !in allowed
                                val alpha by animateFloatAsState(if (dimmed) 0.25f else 1f, tween(160), label = "reactionCell")
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = editing) {
                                            val draft = (draftAllowed ?: current.allowedOf(emojis)).toMutableSet()
                                            if (!draft.remove(animoji.emoji)) draft.add(animoji.emoji)
                                            draftAllowed = draft
                                        }
                                        .graphicsLayer { this.alpha = alpha },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AnimojiGlyph(animoji.emoji, size = 32.dp)
                                }
                            }
                        }
                    }
                }
                if (restricted && !editing) {
                    Spacer(Modifier.height(16.dp))
                    SettingsCard {
                        ActionRow(Symbols.refresh, stringResource(R.string.reactions_reset), cs.error, enabled = !saving && catalog.isNotEmpty()) {
                            draftAllowed = emojis.toSet()
                            editing = false
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChannelLinkScreen(chatId: Long, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val opener = rememberMaxLinkOpener(navigator)
    val context = androidx.compose.ui.platform.LocalContext.current
    val rights = rememberAdminRights(chatId) ?: return
    val link = rights.link
    var busy by remember { mutableStateOf(false) }
    var confirmingRevoke by remember { mutableStateOf(false) }
    var showingQr by remember { mutableStateOf(false) }
    val meta by remember(chatId) { account.chats.metaFlow(chatId) }.collectAsState(initial = null)
    val failed = stringResource(R.string.admin_action_failed)
    val copied = stringResource(R.string.shared_link_copied)
    val sent = stringResource(R.string.call_link_sent)
    val sendFailed = stringResource(R.string.call_link_send_failed)
    val revoked = stringResource(R.string.channel_invite_revoked)
    val rules = account.chatAdmin.channelLinkRules.collectAsStateWithLifecycle().value
    val canEdit = rules?.editableBy(rights) == true
    val prefix = rules?.namePrefix
    var confirmingPrivate by remember(chatId, canEdit, rights.isPublic, link) { mutableStateOf(false) }
    val currentName = remember(rights.isPublic, link) {
        if (rights.isPublic) ChannelNameCheck.currentName(link) else ""
    }
    var request by rememberSaveable(chatId, canEdit, rights.isPublic, link) { mutableIntStateOf(0) }
    var eligibility by remember(chatId, canEdit, request, rights.isPublic, link) {
        mutableStateOf<PublicChannelEligibility?>(null)
    }
    val checking = canEdit && !rights.isPublic && request > 0 && eligibility == null
    if (checking) {
        LaunchedEffect(chatId, request, link) {
            eligibility = try {
                account.chatAdmin.publicChannelEligibility(chatId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ApiException) {
                showNotification(failure.error.text(context))
                PublicChannelEligibility.Failed
            } catch (_: Exception) {
                PublicChannelEligibility.Failed
            }
        }
    }
    val editing = canEdit && (rights.isPublic || eligibility == PublicChannelEligibility.Allowed)
    var draft by rememberSaveable(chatId, currentName, prefix, canEdit, stateSaver = TextFieldValue.Saver) {
        val initial = if (rights.isPublic) currentName else prefix.orEmpty()
        mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
    }
    val name = draft.text.trim()
    var retry by remember { mutableIntStateOf(0) }
    var status by remember(chatId, editing, name, currentName, rules, retry) {
        mutableStateOf(ChannelNameCheck.initial(name, currentName, prefix))
    }
    if (editing && rules != null && status == ChannelNameCheck.Checking) {
        LaunchedEffect(chatId, name, currentName, rules, retry) {
            delay(rules.checkDebounceMs)
            status = try {
                account.chatAdmin.checkChannelName(chatId, name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ChannelNameCheck.Failed()
            }
        }
    }

    fun changeLink(fullName: String?) {
        if (busy || !canEdit) return
        if (fullName == null && !rights.isPublic) return
        if (fullName != null && (status != ChannelNameCheck.Available || draft.text.trim() != fullName)) return
        busy = true
        val pending = account.scope.async { account.chatAdmin.setChannelPublicLink(chatId, fullName) }
        scope.launch {
            try {
                when (val result = pending.await()) {
                    ChannelLinkChange.Saved -> {
                        status = ChannelNameCheck.Current
                        showNotification(context.getString(R.string.channel_link_saved))
                    }
                    ChannelLinkChange.Taken -> {
                        if (fullName != null) status = ChannelNameCheck.Taken(null)
                        showNotification(context.getString(R.string.channel_link_taken))
                    }
                    is ChannelLinkChange.Failed -> showNotification(result.error.text(context))
                    is ChannelLinkChange.Unconfirmed -> {
                        request = 0
                        if (fullName != null) status = ChannelNameCheck.Failed()
                        showNotification(context.getString(
                            if (result.reloaded) R.string.channel_link_unconfirmed else R.string.channel_link_reload_failed,
                        ))
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showNotification(failed)
            } finally {
                busy = false
            }
        }
    }

    AdminScaffold(stringResource(R.string.channel_type_title), onBack, actions = {
        if (editing) {
            TextButton(
                enabled = !busy && status == ChannelNameCheck.Available,
                onClick = { changeLink(name) },
            ) {
                Text(stringResource(R.string.edit_profile_save))
            }
        }
    }) {
        SettingsCard {
            TypeOption(
                stringResource(R.string.channel_type_private), stringResource(R.string.channel_type_private_hint),
                selected = !rights.isPublic && !editing, enabled = canEdit && !busy && (rights.isPublic || request > 0),
            ) {
                if (rights.isPublic) confirmingPrivate = true else request = 0
            }
            SettingsDivider()
            TypeOption(
                stringResource(R.string.channel_type_public), stringResource(R.string.channel_type_public_hint),
                selected = rights.isPublic || editing, enabled = canEdit && !busy && !editing && !checking,
            ) {
                request++
            }
            if (!canEdit) {
                Text(
                    stringResource(when {
                        !rights.isOwner -> R.string.channel_link_owner_only
                        rules == null -> R.string.channel_link_settings_unavailable
                        else -> R.string.channel_link_disabled
                    }),
                    color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            } else if (editing) {
                PublicChannelNameField(draft, status, enabled = !busy, onChange = { draft = it }, onRetry = { retry++ })
            } else if (request > 0) {
                ChannelEligibilityMessage(eligibility)
            }
            if (link != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(cs.surfaceContainerHighest)
                        .padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(link, color = cs.onSurface, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(vertical = 14.dp))
                    IconButton(onClick = { showingQr = true }, enabled = !busy) {
                        SymbolIcon(Symbols.qr_code_2, color = cs.primary)
                    }
                    if (!rights.isPublic && rights.canManageFollowers) {
                        IconButton(onClick = { confirmingRevoke = true }, enabled = !busy) {
                            SymbolIcon(Symbols.autorenew, color = cs.onSurfaceVariant)
                        }
                    }
                }
            }
            Text(
                stringResource(when {
                    link == null -> R.string.link_qr_unavailable
                    rights.isPublic -> R.string.channel_link_public_caption
                    else -> R.string.channel_invite_link_caption
                }),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 14.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            SettingsNavTile(
                icon = Symbols.business_center,
                label = stringResource(R.string.channel_business_title),
                subtitle = stringResource(R.string.channel_business_hint),
                isLast = true,
                onTap = { if (!opener.open(BUSINESS_BOT)) openExternalUrl(context, BUSINESS_BOT) },
            )
        }
        if (link != null) {
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                ActionRow(Symbols.content_copy, stringResource(R.string.shared_copy_link), cs.onSurface, enabled = !busy) {
                    clipboard.setText(AnnotatedString(link))
                    showNotification(copied)
                }
                SettingsDivider()
                ActionRow(Symbols.forward, stringResource(R.string.channel_invite_send_in_max), cs.onSurface, enabled = !busy) {
                    val target = navigator ?: return@ActionRow
                    target.push("ForwardPicker") {
                        ForwardPickerScreen(onBack = { target.pop() }, onPick = { chat ->
                            target.pop()
                            scope.launch {
                                val body = account.crypto.outgoing(chat.id, link)
                                showNotification(if (body != null && account.outbox.enqueue(chat.id, body) != null) sent else sendFailed)
                            }
                        })
                    }
                }
            }
        }
        if (rights.canManageFollowers) {
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                SettingsToggleTile(
                    icon = Symbols.how_to_reg,
                    label = stringResource(R.string.channel_join_requests),
                    value = "JOIN_REQUEST" in rights.options,
                    enabled = !busy,
                    onChanged = { on ->
                        busy = true
                        scope.launch {
                            if (!account.chatAdmin.setOptions(chatId, mapOf("JOIN_REQUEST" to on))) showNotification(failed)
                            busy = false
                        }
                    },
                )
            }
            Text(
                stringResource(R.string.channel_join_requests_hint),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
            )
        }
    }

    if (showingQr) {
        ChatQrSheet(name = meta?.title.orEmpty(), avatarUrl = meta?.avatarUrl, link = link, onDismiss = { showingQr = false })
    }

    if (confirmingPrivate) {
        ConfirmCard(
            title = stringResource(R.string.channel_link_private_title),
            message = stringResource(R.string.channel_link_private_confirm),
            confirmLabel = stringResource(R.string.channel_link_private_action),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                confirmingPrivate = false
                changeLink(null)
            },
            onDismiss = { confirmingPrivate = false },
        )
    }

    if (confirmingRevoke) {
        ConfirmCard(
            title = stringResource(R.string.channel_invite_revoke),
            message = stringResource(R.string.channel_invite_revoke_confirm),
            confirmLabel = stringResource(R.string.channel_invite_revoke_action),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                confirmingRevoke = false
                busy = true
                scope.launch {
                    showNotification(if (account.chatAdmin.revokeInviteLink(chatId)) revoked else failed)
                    busy = false
                }
            },
            onDismiss = { confirmingRevoke = false },
        )
    }
}

private const val BUSINESS_BOT = "https://max.ru/business_channel_bot"

@Composable
private fun TypeOption(title: String, hint: String, selected: Boolean, enabled: Boolean, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onTap)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W500)
            Text(hint, color = cs.onSurfaceVariant, fontSize = 13.sp)
        }
        if (selected) {
            Spacer(Modifier.width(12.dp))
            SymbolIcon(Symbols.check, color = cs.primary, size = 22.dp)
        }
    }
}

/**
 * Port of `channel_followers_screen.dart`: the subscribers, CHAT_MEMBERS 50 at a time, each with
 * the owner's or an admin's role; "Add subscribers" and "Invite by link" for those who may, and
 * "Remove" on a plain subscriber. Deviation: the search filters what is loaded.
 */
@Composable
fun FollowersScreen(chatId: Long, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val rights = rememberAdminRights(chatId) ?: return
    val members = remember { mutableStateListOf<ChatMember>() }
    var marker by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reachedEnd by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<ChatMember?>(null) }
    val listState = rememberLazyListState()

    suspend fun loadMore() {
        if (loading || reachedEnd) return
        loading = true
        val page = account.members.page(chatId, marker)
        loading = false
        if (page == null) return
        val known = members.mapTo(HashSet()) { it.id }
        val fresh = page.members.filter { known.add(it.id) }
        members.addAll(fresh)
        if (fresh.isEmpty() || page.marker == marker) reachedEnd = true
        marker = page.marker
    }

    suspend fun reload() {
        members.clear()
        marker = null
        reachedEnd = false
        loadMore()
    }

    val nearEnd by remember {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= listState.layoutInfo.totalItemsCount - 5 } ?: true }
    }
    LaunchedEffect(Unit) { snapshotFlow { nearEnd }.collect { if (it) loadMore() } }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.channel_followers_title), onBack = onBack)
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (rights.canManageFollowers) {
                item(key = "add") {
                    ActionRow(Symbols.person_add, stringResource(R.string.channel_add_followers), cs.primary) { adding = true }
                }
            }
            if (rights.link != null) {
                item(key = "link") {
                    ActionRow(Symbols.link, stringResource(R.string.chat_info_invite_by_link), cs.primary) {
                        navigator?.push("ChannelLink") { ChannelLinkScreen(chatId, onBack = { navigator.pop() }) }
                    }
                }
            }
            items(members, key = { it.id }) { member ->
                val me = member.id == rights.myId
                val role = when {
                    rights.isOwner(member.id) -> stringResource(R.string.chat_info_role_owner)
                    rights.isAdmin(member.id) -> stringResource(R.string.chat_info_role_admin)
                    else -> null
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        MemberRow(
                            name = member.name,
                            avatarUrl = member.avatarUrl,
                            subtitle = when {
                                role != null && me -> stringResource(R.string.admin_role_you, role)
                                role != null -> role
                                else -> null
                            },
                            chevron = false,
                            onTap = if (me) {
                                null
                            } else {
                                {
                                    account.chats.rememberDialog(member.id, member.name, member.avatarUrl)
                                    navigator?.pushProfile("ChatInfo") { ChatInfoScreen(chatId = member.id xor account.accountId, onBack = { navigator.pop() }) }
                                }
                            },
                        )
                    }
                    if (rights.canRemoveMembers && role == null && !me) {
                        IconButton(onClick = { removing = member }) {
                            SymbolIcon(Symbols.person_remove, color = cs.onSurfaceVariant, size = 22.dp)
                        }
                    }
                }
            }
            if (loading) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp), color = cs.primary, strokeWidth = 2.5.dp)
                    }
                }
            } else if (members.isEmpty() && reachedEnd) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.channel_followers_empty),
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
            }
        }
    }

    if (adding) {
        AddMembersSheet(
            chatId = chatId,
            existing = members.mapTo(HashSet()) { it.id } + rights.adminIds,
            onDismiss = { adding = false },
            onAdded = {
                adding = false
                scope.launch { reload() }
            },
        )
    }
    removing?.let { member ->
        val removed = stringResource(R.string.member_removed)
        val failed = stringResource(R.string.admin_action_failed)
        ConfirmCard(
            title = stringResource(R.string.member_remove_title),
            message = stringResource(R.string.member_remove_confirm, member.name),
            confirmLabel = stringResource(R.string.follower_remove),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                removing = null
                scope.launch {
                    val ok = account.chatAdmin.removeMember(chatId, member.id)
                    showNotification(if (ok) removed else failed)
                    if (ok) members.removeAll { it.id == member.id }
                }
            },
            onDismiss = { removing = null },
        )
    }
}
