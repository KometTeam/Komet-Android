package pw.komet.app.frontend.calls.call

import android.app.KeyguardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.backend.session.AccountSession
import pw.komet.app.core.calls.CallDevice
import pw.komet.app.core.calls.CallManager
import pw.komet.app.core.calls.CallPhase
import pw.komet.app.core.calls.CallQuality
import pw.komet.app.core.calls.CallState
import pw.komet.app.core.calls.CallVideo
import pw.komet.app.core.calls.GroupCall
import pw.komet.app.core.calls.GroupParticipant
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.core.security.AppLock
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.safeBarsPadding
import pw.komet.app.ui.theme.UnboundedFontFamily

private val LocalDevice = GroupParticipant(CallDevice("local", "", -1L), null, true, null, null)

private class GroupPresentation : ViewModel() {
    val selection = mutableStateOf(SpeakerSelection())
    var previous = emptyList<GroupParticipant>()
}

@Composable
internal fun GroupCallScreen(
    state: CallState,
    group: GroupCall,
    account: AccountSession?,
    video: CallVideo?,
    preview: GroupPreview,
    onCamera: () -> Unit,
    onFlip: (() -> Unit)?,
    onMinimize: () -> Unit,
) {
    val title = group.title ?: stringResource(R.string.call_link_group_call)
    val route by CallManager.router.route.collectAsStateWithLifecycle()
    val routes by CallManager.router.available.collectAsStateWithLifecycle()
    val selfTalking by CallManager.selfTalking.collectAsStateWithLifecycle()
    val frames = rememberGroupVideo(video, state.key)
    val roster = remember(group.participants) {
        if (group.participants.any { it.self }) group.participants else listOf(LocalDevice) + group.participants
    }
    val identities = rememberIdentities(account, roster)
    val presentation = viewModel(key = "group-call-${state.key}") { GroupPresentation() }
    var selection by presentation.selection
    val members = remember(presentation, roster, selection.pinned) {
        orderedParticipants(presentation.previous, roster, selection.pinned)
    }
    SideEffect { presentation.previous = members }
    val scope = rememberCoroutineScope()
    var controls by rememberSaveable { mutableStateOf(true) }
    val chrome = controls || state.held || state.phase != CallPhase.Active
    var showMembers by rememberSaveable { mutableStateOf(false) }
    val fallback = stringResource(R.string.call_participant_fallback)
    PeerTheme(title) {
        val cs = MaterialTheme.colorScheme
        BoxWithConstraints(Modifier.fillMaxSize().background(cs.surface)) {
            val landscape = maxWidth > maxHeight
            val capacity = galleryCapacity(constraints.maxWidth, constraints.maxHeight)
            val stripSize = if (minOf(maxWidth, maxHeight) <= 360.dp) 96.dp else 120.dp
            val pages = remember(members, capacity) { GroupPages(members, capacity) }
            val pager = rememberPagerState(initialPage = pages.firstGallery) { pages.count }
            var wasAlone by remember { mutableStateOf(!pages.speaker) }
            LaunchedEffect(roster, group.dominant, capacity) {
                val next = selection.update(roster, group.dominant)
                val newShare = next.autoPin != null && next.autoPin != selection.autoPin
                selection = next
                val firstJoin = wasAlone && pages.speaker
                wasAlone = !pages.speaker
                when {
                    newShare -> pager.scrollToPage(0)
                    firstJoin -> pager.scrollToPage(pages.firstGallery)
                    pager.currentPage >= pages.count -> pager.scrollToPage(pages.count - 1)
                }
            }
            fun openPage(page: Int) {
                scope.launch {
                    if (AppearanceConfig.motion) pager.animateScrollToPage(page) else pager.scrollToPage(page)
                }
            }
            fun pin(device: CallDevice) {
                selection = selection.togglePin(device)
                if (selection.pinned != null) openPage(0)
            }
            val tile: GroupTileContent = { member, kind, visible, modifier ->
                val device = member.device
                val network = group.network[device]
                val muted = if (member.self) state.muted else member.muted == true
                GroupCallTile(
                    member = member,
                    identity = identities[device] ?: GroupIdentity(fallback, fallback, null),
                    kind = kind,
                    video = frames,
                    preview = preview,
                    visible = visible && video != null,
                    cameraOn = state.cameraOn,
                    muted = muted,
                    speaking = !muted && state.mediaEnabled && (if (member.self) selfTalking else device in group.speaking),
                    poorConnection = if (member.self) state.quality == CallQuality.Poor else network?.bad == true || network?.stalled == true,
                    pinned = selection.pinned == device,
                    onClick = {
                        if (kind == TileKind.Strip) selection = selection.select(device)
                        else if (state.mediaEnabled) controls = !controls
                    },
                    onPin = if (pages.speaker && device in identities) ({ pin(device) }) else null,
                    modifier = modifier,
                )
            }
            Column(Modifier.fillMaxSize().safeBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (chrome) {
                    GroupBar(
                        state, title, members.size, onMinimize, onFlip,
                        onMembers = { showMembers = true },
                        onSpeaker = if (pages.speaker && pager.currentPage != 0) ({ openPage(0) }) else null,
                        onGrid = if (pages.speaker && pager.currentPage == 0) ({ openPage(pages.firstGallery) }) else null,
                    )
                }
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.weight(1f).fillMaxWidth().background(cs.surface),
                    key = { it - pages.firstGallery },
                ) { page ->
                    val visible by remember(pager, page) {
                        derivedStateOf { pager.layoutInfo.visiblePagesInfo.any { it.index == page } }
                    }
                    if (pages.speaker && page == 0) {
                        selection.large(members, group.dominant)?.let { large ->
                            GroupSpeakerPage(members, large, landscape, stripSize, visible, tile)
                        }
                    } else {
                        GroupGalleryPage(pages.gallery(page), page == pages.firstGallery, capacity, landscape, visible, tile)
                    }
                }
                if (chrome) {
                    Box(Modifier.fillMaxWidth().height(12.dp), contentAlignment = Alignment.Center) {
                        GroupPageIndicator(pager.currentPage, pages.count)
                    }
                    Box(Modifier.widthIn(max = 480.dp)) {
                        ActiveControls(
                            state, route, routes,
                            onHangUp = CallManager::hangUp,
                            onResume = CallManager::resume,
                            onMute = CallManager::setMuted,
                            onRoute = CallManager.router::select,
                            onCamera = onCamera,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            if (showMembers) {
                GroupMembers(members, identities, state.muted, onDismiss = { showMembers = false })
            }
        }
    }
}

@Composable
private fun rememberIdentities(
    account: AccountSession?,
    members: List<GroupParticipant>,
): Map<CallDevice, GroupIdentity> {
    val profile = account?.profile?.profile?.collectAsStateWithLifecycle()?.value
    val revision = account?.contacts?.revision?.collectAsStateWithLifecycle()?.value
    val users = remember(members) { members.filterNot { it.self }.mapNotNullTo(mutableSetOf()) { it.userId } }
    LaunchedEffect(account, users) {
        if (users.isNotEmpty()) account?.contacts?.resolve(users)
    }
    val context = LocalContext.current
    val you = stringResource(R.string.call_participant_you)
    val fallback = stringResource(R.string.call_participant_fallback)
    return remember(account, members, revision, profile, context, you, fallback) {
        members.associate { member ->
            val contact = member.userId?.let { account?.contacts?.get(it) }
            val identity = if (member.self) {
                GroupIdentity(you, profile?.fullName?.takeIf { it.isNotBlank() } ?: you, profile?.avatarUrl)
            } else {
                val name = contact?.name?.takeIf { it.isNotBlank() }
                    ?: member.userId?.let { context.getString(R.string.user_placeholder_name, it) } ?: fallback
                GroupIdentity(name, name, contact?.avatarUrl)
            }
            member.device to identity
        }
    }
}

@Composable
private fun GroupBar(
    state: CallState,
    title: String,
    count: Int,
    onMinimize: () -> Unit,
    onFlip: (() -> Unit)?,
    onMembers: () -> Unit,
    onSpeaker: (() -> Unit)?,
    onGrid: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    val minimize = stringResource(R.string.call_tooltip_minimize)
    val members = stringResource(R.string.call_participants_title, count)
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onMinimize, modifier = Modifier.semantics { contentDescription = minimize }) {
            SymbolIcon(Symbols.keyboard_arrow_down, color = cs.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, color = cs.onSurface, fontFamily = UnboundedFontFamily, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val status = when {
                state.phase == CallPhase.Ended -> stringResource(endText(state.end))
                state.held -> stringResource(R.string.call_status_on_hold)
                state.phase != CallPhase.Active -> stringResource(R.string.call_status_connecting)
                else -> stringResource(
                    R.string.group_call_subtitle,
                    pluralStringResource(R.plurals.chat_call_participants, count, count),
                    elapsed(state.connectedAt),
                )
            }
            Text(
                status, color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onMembers, modifier = Modifier.semantics { contentDescription = members }) {
            SymbolIcon(Symbols.group, color = cs.onSurfaceVariant)
        }
        GroupActions(state, onSpeaker, onGrid, onFlip)
    }
}

@Composable
private fun GroupActions(state: CallState, onSpeaker: (() -> Unit)?, onGrid: (() -> Unit)?, onFlip: (() -> Unit)?) {
    val context = LocalContext.current
    val notify = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    val id = state.conversationId
    var menu by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var loading by remember(id) { mutableStateOf(false) }
    val label = stringResource(R.string.attach_sheet_more_actions)
    fun invite(share: Boolean) {
        menu = false
        if (loading || id == null || locked) return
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
        IconButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = label }) {
            if (loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else SymbolIcon(Symbols.more_vert, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (onSpeaker != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.group_call_show_speaker)) },
                onClick = { menu = false; onSpeaker() },
            )
            if (onGrid != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.group_call_show_grid)) },
                onClick = { menu = false; onGrid() },
            )
            if (onFlip != null && state.cameraOn && state.mediaEnabled) DropdownMenuItem(
                text = { Text(stringResource(R.string.call_camera_switch)) },
                onClick = { menu = false; onFlip() },
            )
            if (!locked && id != null && state.phase == CallPhase.Active) {
                DropdownMenuItem(text = { Text(stringResource(R.string.shared_copy_link)) }, onClick = { invite(false) }, enabled = !loading)
                DropdownMenuItem(text = { Text(stringResource(R.string.group_invite_share)) }, onClick = { invite(true) }, enabled = !loading)
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.call_info_title)) }, onClick = { menu = false; details = true })
        }
    }
    if (details) CallInfoSheet(state, onDismiss = { details = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupMembers(
    members: List<GroupParticipant>,
    identities: Map<CallDevice, GroupIdentity>,
    muted: Boolean,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerLow,
    ) {
        Text(
            stringResource(R.string.call_participants_title, members.size),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            color = cs.onSurface, style = MaterialTheme.typography.titleLarge, fontFamily = UnboundedFontFamily,
        )
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            items(members, key = { it.tileKey }, contentType = { "member" }) { member ->
                val identity = identities.getValue(member.device)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ContactAvatar(identity.avatarName, size = 40.dp, avatarUrl = identity.avatarUrl)
                    Text(identity.name, Modifier.weight(1f), color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (if (member.self) muted else member.muted == true) {
                        val off = stringResource(R.string.call_peer_mic_off)
                        SymbolIcon(Symbols.mic_off, color = cs.onSurfaceVariant, modifier = Modifier.semantics { contentDescription = off })
                    }
                }
            }
        }
    }
}
