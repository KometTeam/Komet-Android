package pw.komet.app.frontend.chats.info

import pw.komet.app.frontend.calls.call.rememberCallsReachable
import pw.komet.app.frontend.calls.call.rememberChatCall
import pw.komet.app.frontend.calls.call.rememberStartCall
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import kotlinx.coroutines.coroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.material3.IconButton
import pw.komet.app.data.links.ProfileLink
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.platform.LocalContext
import pw.komet.app.frontend.widgets.ConfirmCard
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.IntOffset
import androidx.core.view.WindowCompat
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.min
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.R
import pw.komet.app.data.complaints.ComplaintTarget
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.BotCommandRow
import pw.komet.app.frontend.chats.rememberBotInfo
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.chats.chat.viewer.AccountMediaViewerSource
import pw.komet.app.frontend.chats.chat.viewer.MediaViewerOverlay
import pw.komet.app.frontend.chats.chat.viewer.ViewerBackdrop
import pw.komet.app.frontend.chats.chat.viewer.MediaViewerRequest
import pw.komet.app.frontend.chats.chat.formatLastSeen
import pw.komet.app.frontend.contacts.ContactAvatar
import pw.komet.app.frontend.chats.rememberToggleMute
import pw.komet.app.frontend.widgets.KometPill
import pw.komet.app.frontend.stories.openStories
import pw.komet.app.frontend.stories.rememberStoryRing
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalScreenTransitionProgress
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.LocalShowUndo
import pw.komet.app.frontend.widgets.ChatQrSheet
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

data class ProfileTransitionOrigin(
    val avatar: Rect,
    val name: Rect?,
)

@Composable
fun ChatInfoScreen(
    chatId: Long,
    onBack: () -> Unit,
    openedFromChat: Boolean = false,
    transitionOrigin: ProfileTransitionOrigin? = null,
) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val startCall = rememberStartCall()
    val startVideo = rememberStartCall(video = true)
    val scope = rememberCoroutineScope()
    val infoService = remember(account) { ChatInfoService(account) }
    val viewerSource = remember(account) { AccountMediaViewerSource(account) }
    val fallback by remember(chatId, account) { account.chats.metaFlow(chatId) }
        .collectAsStateWithLifecycle(initialValue = remember(chatId, account) { account.chats.meta(chatId) })
    val notPorted = stringResource(R.string.feature_not_ported)
    val unknownChatTitle = stringResource(
        if (fallback?.isSavedMessages == true) R.string.chat_title_saved_messages else R.string.chat_title_unknown,
    )
    val refreshFailed = stringResource(R.string.chat_info_refresh_failed)
    val addContactFailed = stringResource(R.string.add_contact_error)
    val contactAdded = stringResource(R.string.nfc_contact_added)
    var details by remember(chatId) { mutableStateOf<ChatInfoDetails?>(null) }
    var addingContact by remember { mutableStateOf(false) }
    var mediaViewer by remember(chatId) { mutableStateOf<MediaViewerRequest?>(null) }
    val transition = LocalScreenTransitionProgress.current

    LaunchedEffect(chatId, transition) {
        val request = async {
            try {
                Result.success(infoService.load(chatId))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
        snapshotFlow { transition.value }.first { it >= 0.999f }
        val result = request.await()
        if (result.isSuccess) {
            details = result.getOrNull()
        } else {
            showNotification(refreshFailed)
        }
    }

    val type = details?.type ?: fallback?.type ?: "DIALOG"
    val peer = details?.peer
    val botId = peer?.takeIf {
        type == "DIALOG" && chatId != 0L && it.id != account.accountId && !it.deleted &&
            (it.bot || account.contacts.knownBot(it.id) == true)
    }?.id
    val botInfo = rememberBotInfo(botId)
    val bot = fallback?.bot?.takeIf { it.id == botId }
    val showUndo = LocalShowUndo.current
    var changingBot by remember(chatId) { mutableStateOf(false) }
    val botAbout = botInfo?.about ?: peer?.bio
    val sendFailed = stringResource(R.string.chat_list_share_send_failed)
    val dialogPeerId = (peer?.id ?: fallback?.otherId)?.takeIf {
        type == "DIALOG" && chatId != 0L && fallback?.isSavedMessages != true && it != 0L && it != account.accountId && peer?.deleted != true &&
            peer?.bot != true && account.contacts.knownBot(it) != true
    }
    LaunchedEffect(account, dialogPeerId) {
        dialogPeerId?.let { account.stories.loadPeers(listOf(it)) }
    }
    val storyRing = rememberStoryRing(dialogPeerId)
    val title = details?.title ?: fallback?.title ?: unknownChatTitle
    val listed by account.chats.chats.collectAsStateWithLifecycle()
    val archived by account.chats.archivedChats.collectAsStateWithLifecycle()
    val chat = listed.firstOrNull { it.id == chatId } ?: archived.firstOrNull { it.id == chatId }
    val muted = chat?.isMuted == true
    val groupCall = rememberChatCall(fallback?.takeIf { chat != null })
    val resources = LocalContext.current.resources
    var menuOpen by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<ChatInfoConfirm?>(null) }
    var editingContact by remember { mutableStateOf(false) }
    var addingMembers by remember { mutableStateOf(false) }
    var removingMember by remember { mutableStateOf<ChatMemberInfo?>(null) }
    var reportingChannel by remember { mutableStateOf(false) }
    var showingQr by remember { mutableStateOf(false) }
    var qrLink by remember { mutableStateOf<String?>(null) }
    val blockedIds by account.blacklist.blocked.collectAsStateWithLifecycle()
    val blockablePeer = details?.peer?.takeIf { type == "DIALOG" && chatId != 0L && it.id != account.accountId && !it.deleted }
    LaunchedEffect(blockablePeer?.id) {
        if (blockablePeer != null && account.blacklist.blocked.value == null) account.blacklist.load()
    }
    val peerBlocked = blockablePeer != null && blockedIds?.contains(blockablePeer.id) == true
    val blockPeer = rememberBlockPeer(chatId)
    val rights = rememberAdminRights(chatId)
    val groupsPeerId = (peer?.id ?: fallback?.otherId)?.takeIf {
        type == "DIALOG" && chatId != 0L && it > 0L && it != account.accountId
    }
    val commonGroups = rememberProfileCommonGroups(groupsPeerId)
    val hasGroups = commonGroups?.groups?.isNotEmpty() == true
    val tabs = remember(type, hasGroups) {
        ProfileTab.entries.filter { tab ->
            when (tab) {
                ProfileTab.Members -> type == "CHAT"
                ProfileTab.CommonGroups -> hasGroups
                else -> true
            }
        }
    }
    var selectedTab by remember(chatId, type, groupsPeerId) { mutableStateOf(tabs.first()) }
    val tabIndicator = remember(chatId, type) { ProfileTabIndicator() }
    var tabsIndex by remember(chatId) { mutableIntStateOf(-1) }
    var pinnedTab by remember(chatId) { mutableStateOf<ProfileTab?>(null) }
    val membersState = remember(chatId, account) { GroupMembersState(chatId, account) }
    val viewerBackdrop = remember { ViewerBackdrop() }
    LaunchedEffect(rights) {
        rights?.let { membersState.relabel(it.ownerId, it.adminIds.toSet() - it.ownerId) }
    }
    val sharedState = rememberSharedContentState(chatId, details?.anchorMessageId, transition, selectedTab.shared)
    val months = stringArrayResource(R.array.months_full)
    val sharedActions = rememberSharedContentActions(chatId) { item, origin ->
        val media = item.media ?: return@rememberSharedContentActions
        mediaViewer = MediaViewerRequest(
            chatId = chatId,
            messageId = item.messageId,
            senderId = item.senderId,
            time = item.time,
            caption = item.text,
            media = listOf(media),
            initialIndex = 0,
            origin = origin,
            sourceName = details?.title ?: fallback?.title.orEmpty(),
        )
    }

    fun canRemove(member: ChatMemberInfo): Boolean =
        rights?.canRemoveMembers == true && !member.owner && !member.admin && member.profile.id != account.accountId

    fun removeMember(member: ChatMemberInfo) {
        removingMember = member
    }

    fun reload() {
        scope.launch { runCatching { details = infoService.load(chatId) } }
        if (type == "CHAT") scope.launch { membersState.reload() }
    }
    val canDelete = canDeleteChat(chatId, type)

    val toggleMute = rememberToggleMute(chatId, muted)

    val removeWithUndo = rememberChatRemoval(chatId, stringResource(R.string.chat_info_leave_failed))
    val removeBot = rememberChatRemoval(chatId, stringResource(R.string.bot_remove_failed))
    val avatarUrl = details?.avatarUrl ?: fallback?.avatarUrl
    val verified = details?.verified ?: fallback?.verified ?: false

    fun openChat() {
        if (openedFromChat) {
            onBack()
            return
        }
        val target = navigator ?: return
        target.push("Chat") { ChatScreen(chatId = chatId, onBack = { target.pop() }) }
    }

    fun openMember(member: ChatMemberInfo) {
        val profile = member.profile
        if (profile.id == account.accountId || profile.deleted) return
        account.chats.rememberDialog(profile.id, profile.name.orEmpty(), profile.avatarUrl)
        val dialogId = profile.id xor account.accountId
        val target = navigator ?: return
        target.pushProfile("ChatInfo") {
            ChatInfoScreen(
                chatId = dialogId,
                onBack = { target.pop() },
            )
        }
    }

    fun openSettings(info: ChatInfoDetails) {
        val target = navigator ?: return
        target.push("GroupSettings") {
            ChatSettingsScreen(
                chatId = chatId,
                channel = type == "CHANNEL",
                initialTitle = info.title.orEmpty(),
                initialDescription = info.description.orEmpty(),
                initialAvatarUrl = info.avatarUrl,
                onBack = { target.pop() },
                onChanged = ::reload,
                onLeave = {
                    target.pop()
                    confirming = ChatInfoConfirm.Leave
                },
            )
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = profileOpenProgress(transition.value) }
                .background(cs.surface),
        )
        val density = LocalDensity.current
        val listState = rememberLazyListState()
        val profileWidth = maxWidth
        val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navigationInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val collapsedHeader = statusInset + 232.dp
        val collapsedPx = with(density) { collapsedHeader.toPx() }
        val expandedPx = if (avatarUrl.isNullOrEmpty()) {
            collapsedPx
        } else {
            minOf(with(density) { profileWidth.toPx() }, with(density) { maxHeight.toPx() } * 0.62f)
                .coerceAtLeast(collapsedPx)
        }
        val maxExpansionPx = (expandedPx - collapsedPx).coerceAtLeast(0f)
        val pullState = remember(chatId, maxExpansionPx) { ProfilePullState(maxExpansionPx) }
        ProfileStatusBarStyle(pullState)
        var pullEnabled by remember(chatId) { mutableStateOf(false) }
        LaunchedEffect(transition) {
            snapshotFlow { transition.value }.first { it >= 0.999f }
            delay(120)
            pullEnabled = true
        }
        val pullConnection = remember(listState, pullState, pullEnabled) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (!pullEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
                    val delta = available.y
                    val atTop = listState.firstVisibleItemIndex == 0 &&
                        listState.firstVisibleItemScrollOffset == 0
                    val consumed = when {
                        delta > 0f && atTop && pullState.expansionPx < pullState.maxExpansionPx ->
                            delta.coerceAtMost(pullState.maxExpansionPx - pullState.expansionPx)
                        delta < 0f && pullState.expansionPx > 0f ->
                            delta.coerceAtLeast(-pullState.expansionPx)
                        else -> 0f
                    }
                    if (consumed != 0f) pullState.expansionPx += consumed
                    return Offset(0f, consumed)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (available.y == 0f && pullState.progress == 1f) return Velocity.Zero
                    if (pullState.expansionPx <= 0f || pullState.maxExpansionPx <= 0f) {
                        return Velocity.Zero
                    }
                    val target = if (available.y > 240f ||
                        available.y >= -240f &&
                        pullState.expansionPx >= pullState.maxExpansionPx * 0.46f
                    ) {
                        pullState.maxExpansionPx
                    } else {
                        0f
                    }
                    Animatable(pullState.expansionPx).animateTo(
                        targetValue = target,
                        animationSpec = tween(260, easing = FastOutSlowInEasing),
                    ) { pullState.expansionPx = value }
                    return available
                }
            }
        }
        val expandedHeight = with(density) { expandedPx.toDp() }
        var actionCellHeightPx by remember(chatId) { mutableIntStateOf(0) }
        val viewportPx = with(density) { maxHeight.toPx() }
        val barPx = with(density) { (statusInset + ProfileBarHeight).toPx() }
        val tabsGapPx = with(density) { TabsGap.toPx() }
        val barFadePx = with(density) { 24.dp.toPx() }
        val bottomPadPx = with(density) { (navigationInset + 24.dp).toPx() }
        var fillerPx by remember(chatId) { mutableFloatStateOf(0f) }

        /**
         * A short page is padded out so its strip can still be pinned under the bar: the space
         * from the strip's slot to the end of the list must fill the screen below the bar. It is
         * read off the layout while both ends are on screen, which is always the case when the
         * page is short enough to need it.
         */
        LaunchedEffect(listState, viewportPx, barPx, bottomPadPx) {
            snapshotFlow {
                val visible = listState.layoutInfo.visibleItemsInfo
                val slot = visible.firstOrNull { it.key == "tabs" } ?: return@snapshotFlow null
                val end = visible.firstOrNull { it.key == "filler" } ?: return@snapshotFlow null
                (viewportPx - (barPx - tabsGapPx) - bottomPadPx - (end.offset - slot.offset)).coerceAtLeast(0f)
            }.collect { if (it != null) fillerPx = it }
        }
        fun headerScroll(): Float = if (listState.firstVisibleItemIndex == 0) {
            min(listState.firstVisibleItemScrollOffset.toFloat(), collapsedPx)
        } else {
            collapsedPx
        }
        fun barProgress(): Float = ((headerScroll() - (collapsedPx - barPx - barFadePx)) / barFadePx).coerceIn(0f, 1f)
        fun listShift(): Float = pullState.expansionPx - actionCellHeightPx * pullState.actionsOverlayProgress

        /** Where the tab strip is drawn: under its place in the list, never above the bar; null while below the screen. */
        fun tabsTop(): Float? {
            val visible = listState.layoutInfo.visibleItemsInfo
            val slot = visible.firstOrNull { it.key == "tabs" }
            if (slot != null) return maxOf(slot.offset + collapsedPx + listShift() + tabsGapPx, barPx)
            val firstKey = visible.firstOrNull()?.key as? String ?: return null
            val pastTabs = firstKey.startsWith("shared:") || firstKey.startsWith("member:") || firstKey == "filler"
            return if (pastTabs) barPx else null
        }
        LaunchedEffect(listState) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "tabs" }?.index }
                .collect { index -> if (index != null) tabsIndex = index }
        }

        fun pinTabs() {
            if (tabsIndex >= 0) {
                listState.requestScrollToItem(tabsIndex, (collapsedPx + listShift() - barPx + tabsGapPx).roundToInt())
            }
        }

        /**
         * A page that was pinned stays pinned when another is chosen, as in Telegram. The page's
         * rows replace a loading row once they arrive, and the list then loses its place, so the
         * pin is applied again as the page fills, until the reader scrolls.
         */
        LaunchedEffect(pinnedTab) {
            val tab = pinnedTab ?: return@LaunchedEffect
            coroutineScope {
                launch {
                    snapshotFlow { listState.isScrollInProgress }.first { it }
                    pinnedTab = null
                }
                snapshotFlow {
                    val shared = tab.shared?.let(sharedState::tab)
                    val rows = when (tab) {
                        ProfileTab.Members -> membersState.members.size
                        ProfileTab.CommonGroups -> commonGroups?.groups?.size
                        else -> shared?.items?.size
                    }
                    listOf(shared?.loaded, rows, fillerPx)
                }.collect {
                    withFrameNanos { }
                    pinTabs()
                }
            }
        }

        fun selectTab(tab: ProfileTab) {
            if (tab == selectedTab) return
            val pinned = tabsTop() == barPx
            selectedTab = tab
            if (pinned) {
                pinTabs()
                pinnedTab = tab
            }
        }

        @Composable
        fun ProfileActionsContent(
            modifier: Modifier = Modifier,
            expandedStyle: Boolean = false,
            row: Boolean = true,
            wide: Boolean = true,
        ) {
            val peer = details?.peer
            ProfileActions(
                modifier = modifier,
                row = row,
                wide = wide,
                type = type,
                callEnabled = rememberCallsReachable(),
                canAddContact = peer != null &&
                    !peer.saved && !peer.bot && !peer.deleted &&
                    peer.id != account.accountId,
                addingContact = addingContact,
                expandedStyle = expandedStyle,
                onChat = ::openChat,
                muted = muted,
                onSound = toggleMute,
                onCall = groupCall ?: if (dialogPeerId != null && startCall != null) ({ startCall(dialogPeerId) }) else null,
                onVideoCall = if (dialogPeerId != null && startVideo != null) ({ startVideo(dialogPeerId) }) else null,
                onLeave = { confirming = ChatInfoConfirm.Leave },
                onAddContact = addContact@{
                    val profile = details?.peer ?: return@addContact
                    if (addingContact) return@addContact
                    addingContact = true
                    scope.launch {
                        val saved = infoService.addContact(profile)
                        addingContact = false
                        if (saved == null) {
                            showNotification(addContactFailed)
                        } else {
                            details = details?.copy(peer = saved, title = saved.name)
                            showNotification(contactAdded)
                        }
                    }
                },
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { viewerBackdrop.apply(this) }
                .nestedScroll(pullConnection)
                .tabSwipe(
                    top = { tabsTop() ?: Float.MAX_VALUE },
                    canGo = { direction -> tabs.indexOf(selectedTab) + direction in tabs.indices },
                    onGo = { direction -> tabs.getOrNull(tabs.indexOf(selectedTab) + direction)?.let(::selectTab) },
                    indicator = tabIndicator,
                    selectedIndex = { tabs.indexOf(selectedTab).coerceAtLeast(0) },
                ),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .offset {
                        val actionOverlap = actionCellHeightPx * pullState.actionsOverlayProgress
                        IntOffset(0, (pullState.expansionPx - actionOverlap).roundToInt())
                    }
                    .graphicsLayer {
                        val p = profileOpenProgress(transition.value)
                        alpha = p
                        translationX = PROFILE_BODY_SHIFT.toPx() * (1f - p)
                    },
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = collapsedHeader,
                    end = 16.dp,
                    bottom = navigationInset + 24.dp,
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "actions") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { actionCellHeightPx = it.height }
                            .graphicsLayer { alpha = 1f - pullState.actionsOverlayProgress },
                    ) {
                        ProfileActionsContent(wide = false)
                        Spacer(Modifier.height(8.dp))
                    }
                }
                item(key = "wide_actions") {
                    Column(Modifier.fillMaxWidth()) {
                        ProfileActionsContent(row = false)
                        Spacer(Modifier.height(if (type == "CHANNEL") 8.dp else 16.dp))
                    }
                }

                details?.peer?.let { peer ->
                    if (!peer.realName.isNullOrEmpty()) {
                        item(key = "real_name") {
                            InfoCard(stringResource(R.string.settings_name_in_max), peer.realName)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (!peer.phone.isNullOrEmpty()) {
                        item(key = "phone") {
                            InfoCard(stringResource(R.string.login_phone_number), peer.phone)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (!botAbout.isNullOrEmpty()) {
                        item(key = "bio") {
                            InfoCard(stringResource(R.string.chat_info_bio), botAbout)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (!peer.link.isNullOrEmpty()) {
                        item(key = "peer_link") {
                            InfoCard(stringResource(R.string.contact_profile_info_link), peer.link.withAtPrefix(), onQr = { qrLink = ProfileLink.of(peer.link); showingQr = true })
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }

                details?.let { info ->
                    val link = if (type == "CHANNEL") rights?.link ?: info.link else info.link
                    if (type != "DIALOG" && !link.isNullOrEmpty()) {
                        item(key = "chat_link") {
                            InfoCard(stringResource(R.string.contact_profile_info_link), link.withAtPrefix(), onQr = { qrLink = ProfileLink.of(link); showingQr = true })
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (info.registered) {
                        item(key = "registered") {
                            RegisteredChannelRow()
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (!info.description.isNullOrEmpty() && (botId == null || botAbout.isNullOrEmpty())) {
                        item(key = "description") {
                            InfoCard(
                                stringResource(
                                    if (type == "DIALOG") {
                                        R.string.chat_info_bio
                                    } else {
                                        R.string.contact_profile_info_description
                                    },
                                ),
                                info.description,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (type != "DIALOG" && rights?.isAdmin == true) {
                        item(key = "admins") {
                            SettingsRow(
                                label = stringResource(R.string.admins_title),
                                icon = Symbols.shield_person,
                                value = rights.adminIds.size.toString(),
                                onTap = { navigator?.push("Admins") { AdminsScreen(chatId, onBack = { navigator.pop() }) } },
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (type == "CHANNEL" && rights?.isAdmin == true) {
                        item(key = "followers") {
                            SettingsRow(
                                label = stringResource(R.string.channel_followers_title),
                                icon = Symbols.group,
                                value = account.chats.payloadOf(chatId)?.resolvedParticipantsCount?.takeIf { it > 0 }?.toString(),
                                onTap = { navigator?.push("Followers") { FollowersScreen(chatId, onBack = { navigator.pop() }) } },
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (type != "DIALOG" && rights?.hasSettings == true) {
                        item(key = "settings") {
                            SettingsRow(
                                label = stringResource(
                                    if (type == "CHANNEL") R.string.channel_settings_title else R.string.group_settings_title,
                                ),
                                onTap = { openSettings(info) },
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
                val commands = if (bot?.suspended == true) emptyList() else botInfo?.commands.orEmpty()
                if (commands.isNotEmpty()) {
                    item(key = "bot_commands") { SectionTitle(stringResource(R.string.bot_profile_commands)) }
                    items(commands, key = { "bot_command:${it.botId}:${it.name}" }) { command ->
                        BotCommandRow(command) {
                            openChat()
                            account.scope.launch(Dispatchers.Main) {
                                val text = account.crypto.outgoing(chatId, command.text)
                                if (text == null || account.outbox.enqueue(chatId, text) == null) showNotification(sendFailed)
                            }
                        }
                    }
                }
                if (details != null) {
                    item(key = "tabs") {
                        Spacer(Modifier.height(TabsGap + ProfileTabStripHeight))
                    }
                    if (selectedTab == ProfileTab.Members) {
                        if (rights?.canAddMembers == true) {
                            item(key = "member:add") {
                                AddMemberRow(Modifier) { addingMembers = true }
                            }
                        }
                        val shown = membersState.members.ifEmpty { details?.members.orEmpty() }
                        items(shown, key = { "member:${it.profile.id}" }) { member ->
                            MemberTile(member, ::openMember, ::removeMember.takeIf { canRemove(member) })
                        }
                        if (!membersState.reachedEnd) {
                            item(key = "member:more") {
                                LaunchedEffect(membersState.members.size) { membersState.loadMore() }
                                Box(
                                    Modifier.fillMaxWidth().height(56.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(Modifier.size(20.dp), color = cs.primary, strokeWidth = 2.dp)
                                }
                            }
                        }
                    } else if (selectedTab == ProfileTab.CommonGroups && commonGroups != null) {
                        commonGroupItems(commonGroups) { group ->
                            val target = navigator ?: return@commonGroupItems
                            account.chats.rememberSearchChat(group.id, "CHAT", group.title.orEmpty(), group.avatarUrl)
                            target.push("Chat") { ChatScreen(chatId = group.id, onBack = { target.pop() }) }
                        }
                    } else {
                        sharedContentItems(
                            state = sharedState,
                            kind = selectedTab.shared ?: SharedContentKind.MEDIA,
                            months = months,
                            actions = sharedActions,
                            side = 16.dp,
                        )
                    }
                    item(key = "filler") {
                        Spacer(Modifier.height(with(density) { fillerPx.toDp() }))
                    }
                }
            }
            ProfileMorphHeader(
                modifier = Modifier.graphicsLayer {
                    val scroll = if (listState.firstVisibleItemIndex == 0) {
                        listState.firstVisibleItemScrollOffset.toFloat()
                    } else {
                        collapsedPx
                    }
                    translationY = -min(scroll, collapsedPx)
                },
                title = title,
                subtitle = profileSubtitle(
                    details = details,
                    type = type,
                    peerId = fallback?.otherId,
                    fallbackCount = fallback?.participantsCount ?: 0,
                ),
                avatarUrl = avatarUrl,
                rawAvatarUrl = details?.rawAvatarUrl,
                photos = rememberProfilePhotos(dialogPeerId, avatarUrl, peer?.rawAvatarUrl, peer?.photoId, pullState),
                verticalScroll = listState,
                verified = verified,
                width = profileWidth,
                savedMessages = fallback?.isSavedMessages == true,
                storyPreview = storyRing,
                onStoryTap = { ring -> navigator?.openStories(account.accountId, listOf(ring), ring) },
                collapsedHeight = collapsedHeader,
                expandedHeight = expandedHeight,
                topInset = statusInset,
                pullState = pullState,
                actionsHeightPx = { actionCellHeightPx.toFloat() },
                expandedActions = { ProfileActionsContent(expandedStyle = true, wide = false) },
                transition = transition,
                transitionOrigin = transitionOrigin,
            )
            if (details != null) {
                ProfileTabStrip(
                    tabs = tabs,
                    selected = selectedTab,
                    onSelect = ::selectTab,
                    indicator = tabIndicator,
                    modifier = Modifier
                        .offset { IntOffset(0, (tabsTop() ?: viewportPx).roundToInt()) }
                        .graphicsLayer {
                            val p = profileOpenProgress(transition.value)
                            alpha = if (tabsTop() == null) 0f else p
                            translationX = PROFILE_BODY_SHIFT.toPx() * (1f - p)
                        },
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(statusInset + ProfileBarHeight)
                    .graphicsLayer { alpha = barProgress() }
                    .background(cs.surface),
            ) {
                Text(
                    text = title,
                    color = cs.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.W600,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 64.dp, end = 64.dp, bottom = 15.dp),
                )
            }
            HeaderButton(
                icon = Symbols.arrow_back,
                collapsedColor = cs.onSurface,
                pullState = pullState,
                modifier = Modifier.align(Alignment.TopStart).offset(y = statusInset + 4.dp),
                transition = transition,
                onClick = onBack,
            )
            HeaderButton(
                icon = Symbols.more_vert,
                collapsedColor = cs.onSurface,
                pullState = pullState,
                modifier = Modifier.align(Alignment.TopEnd).offset(y = statusInset + 4.dp),
                transition = transition,
                onClick = { menuOpen = true },
            )
            Box(Modifier.align(Alignment.TopEnd).padding(top = statusInset + 48.dp, end = 8.dp)) {
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = cs.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    if (type == "DIALOG" && details?.peer?.saved == true) {
                        ChatInfoMenuItem(Symbols.edit, stringResource(R.string.edit_contact_menu), cs.onSurface) {
                            menuOpen = false
                            editingContact = true
                        }
                    }
                    if (dialogPeerId != null) {
                        val stories by account.stories.state.collectAsStateWithLifecycle()
                        val hidden = dialogPeerId in stories.hidden
                        ChatInfoMenuItem(
                            if (hidden) Symbols.visibility else Symbols.visibility_off,
                            stringResource(if (hidden) R.string.story_menu_show else R.string.story_menu_hide),
                            cs.onSurface,
                        ) {
                            menuOpen = false
                            scope.launch {
                                val changed = account.stories.setAuthorHidden(dialogPeerId, !hidden)
                                val notice = when {
                                    !changed -> R.string.story_action_failed
                                    hidden -> R.string.story_author_unhidden
                                    else -> R.string.story_author_hidden
                                }
                                showNotification(resources.getString(notice))
                            }
                        }
                    }
                    if (blockablePeer != null && blockedIds != null) {
                        ChatInfoMenuItem(
                            Symbols.block,
                            stringResource(if (peerBlocked) R.string.chat_info_menu_unblock else R.string.chat_info_menu_block),
                            if (peerBlocked) cs.onSurface else cs.error,
                        ) {
                            menuOpen = false
                            blockPeer(blockablePeer, !peerBlocked)
                        }
                    }
                    if (bot?.needsStart == true && !changingBot) {
                        ChatInfoMenuItem(Symbols.play_arrow, stringResource(R.string.bot_start), cs.onSurface) {
                            menuOpen = false
                            changingBot = true
                            scope.launch {
                                try {
                                    if (account.messageActions.startBot(chatId, null) == null) openChat()
                                    else showNotification(resources.getString(R.string.chat_screen_bot_start_failed))
                                } finally {
                                    changingBot = false
                                }
                            }
                        }
                    }
                    if (bot?.canStop == true && !changingBot) {
                        ChatInfoMenuItem(Symbols.remove_circle, stringResource(R.string.bot_stop), cs.error) {
                            menuOpen = false
                            changingBot = true
                            showUndo(
                                resources.getString(R.string.bot_stopped),
                                onCommit = {
                                    account.scope.launch(Dispatchers.Main) {
                                        try {
                                            if (!account.chatActions.stopBot(chatId, deleteChat = false)) {
                                                showNotification(resources.getString(R.string.bot_stop_failed))
                                            }
                                        } finally {
                                            changingBot = false
                                        }
                                    }
                                },
                                onUndo = { changingBot = false },
                            )
                        }
                        if (canDelete && bot.canStopAndDelete) {
                            ChatInfoMenuItem(Symbols.delete, stringResource(R.string.bot_remove_and_stop), cs.error) {
                                menuOpen = false
                                removeBot(resources.getString(R.string.bot_chat_removed)) {
                                    account.chatActions.stopBot(chatId, deleteChat = true)
                                }
                            }
                        }
                    }
                    if (canDelete && bot?.canStop != true && bot?.canDelete != false) {
                        ChatInfoMenuItem(Symbols.delete, stringResource(R.string.chat_info_menu_delete_chat), cs.error) {
                            menuOpen = false
                            confirming = ChatInfoConfirm.Delete
                        }
                    }
                    if (type == "CHANNEL" && chatId != 0L && rights?.ownerId != account.accountId) {
                        ChatInfoMenuItem(Symbols.flag, stringResource(R.string.chat_info_complaint_title), cs.error) {
                            menuOpen = false
                            reportingChannel = true
                        }
                    }
                    ChatInfoMenuItem(Symbols.mop, stringResource(R.string.chat_info_menu_clear_history), cs.error) {
                        menuOpen = false
                        confirming = ChatInfoConfirm.Clear
                    }
                }
            }
        }
        mediaViewer?.let { request ->
            MediaViewerOverlay(request = request, source = viewerSource, onClose = { mediaViewer = null }, backdrop = viewerBackdrop)
        }
    }

    val editedPeer = details?.peer
    if (editingContact && editedPeer != null) {
        pw.komet.app.frontend.contacts.EditContactCard(
            contactId = editedPeer.id,
            name = editedPeer.name.orEmpty(),
            firstName = editedPeer.firstName,
            lastName = editedPeer.lastName,
            onDismiss = {
                editingContact = false
                scope.launch { runCatching { details = infoService.load(chatId) } }
            },
            onRemoved = {
                editingContact = false
                onBack()
            },
        )
    }

    if (addingMembers) {
        pw.komet.app.frontend.chats.create.AddMembersSheet(
            chatId = chatId,
            existing = details?.members.orEmpty().mapTo(HashSet()) { it.profile.id },
            onDismiss = { addingMembers = false },
            onAdded = {
                addingMembers = false
                reload()
            },
        )
    }

    if (showingQr) {
        ChatQrSheet(name = title, avatarUrl = details?.avatarUrl ?: fallback?.avatarUrl, link = qrLink, onDismiss = { showingQr = false })
    }

    if (reportingChannel) {
        ChatComplaintCard(ComplaintTarget.CHANNEL, chatId) { reportingChannel = false }
    }

    removingMember?.let { member ->
        val name = member.profile.name ?: stringResource(R.string.user_placeholder_name, member.profile.id)
        val removed = stringResource(R.string.member_removed)
        ConfirmCard(
            title = stringResource(R.string.member_remove_title),
            message = stringResource(R.string.member_remove_confirm, name),
            confirmLabel = stringResource(R.string.follower_remove),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                removingMember = null
                scope.launch {
                    val ok = account.chatAdmin.removeMember(chatId, member.profile.id)
                    showNotification(if (ok) removed else resources.getString(R.string.error_generic))
                    if (ok) reload()
                }
            },
            onDismiss = { removingMember = null },
        )
    }

    when (confirming) {
        ChatInfoConfirm.Leave -> {
            val channel = type == "CHANNEL"
            ConfirmCard(
                title = stringResource(if (channel) R.string.chat_info_leave_channel_title else R.string.chat_info_leave_group_title),
                message = stringResource(if (channel) R.string.chat_info_leave_channel_message else R.string.chat_info_leave_group_message),
                confirmLabel = stringResource(R.string.chat_info_leave_confirm),
                cancelLabel = stringResource(R.string.chat_info_action_cancel),
                destructive = true,
                onConfirm = {
                    confirming = null
                    removeWithUndo(resources.getString(if (channel) R.string.undo_left_channel else R.string.undo_left_group)) {
                        account.chatActions.leave(chatId)
                    }
                },
                onDismiss = { confirming = null },
            )
        }
        ChatInfoConfirm.Delete -> ChatDangerConfirm(ChatDanger.Delete, chatId, type) { confirming = null }
        ChatInfoConfirm.Clear -> ChatDangerConfirm(ChatDanger.Clear, chatId, type) { confirming = null }
        null -> Unit
    }
}

private enum class ChatInfoConfirm { Leave, Delete, Clear }

/** The strip's place in the list starts with this gap above the strip itself. */
private val TabsGap = 8.dp

/** Telegram's action bar: what the back and menu buttons sit in once the header has gone. */
private val ProfileBarHeight = 56.dp

@Composable
private fun ChatInfoMenuItem(icon: Int, title: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymbolIcon(icon, color = color, size = 20.dp)
                Spacer(Modifier.width(12.dp))
                Text(title, color = color, fontSize = 14.sp, fontWeight = FontWeight.W500)
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun ProfileStatusBarStyle(pullState: ProfilePullState) {
    val view = LocalView.current
    val controller = remember(view) {
        view.context.findActivity()?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView)
        }
    }
    val originalLightIcons = remember(controller) { controller?.isAppearanceLightStatusBars }

    LaunchedEffect(controller, pullState) {
        snapshotFlow {
            (pullState.progress >= 0.58f) to pullState.photoTopIsLight
        }
            .distinctUntilChanged()
            .collect { (photoBehindStatusBar, photoTopIsLight) ->
                controller?.isAppearanceLightStatusBars = if (photoBehindStatusBar) {
                    photoTopIsLight
                } else {
                    originalLightIcons ?: false
                }
            }
    }
    DisposableEffect(controller) {
        onDispose {
            originalLightIcons?.let { controller?.isAppearanceLightStatusBars = it }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * How far Telegram's chat → profile transition has got: its `DecelerateInterpolator` over the
 * linear 180 ms the navigator runs. Everything in the profile moves on it — the avatar and the
 * name flying out of the chat's header, the header filling in, the body sliding 48dp in from
 * the right — while the chat stays where it is underneath.
 */
internal fun profileOpenProgress(raw: Float): Float {
    val t = raw.coerceIn(0f, 1f)
    return 1f - (1f - t) * (1f - t)
}

private val PROFILE_BODY_SHIFT = 48.dp

internal fun Modifier.profileHero(
    origin: Rect?,
    target: () -> Rect?,
    progress: () -> Float,
    dissolve: Boolean = false,
): Modifier =
    graphicsLayer {
        val p = profileOpenProgress(progress())
        if (origin == null) {
            alpha = p
            val scale = 0.92f + 0.08f * p
            scaleX = scale
            scaleY = scale
            return@graphicsLayer
        }
        val destination = target()
        if (destination == null || destination.width <= 0f || destination.height <= 0f) {
            alpha = 0f
            return@graphicsLayer
        }
        alpha = if (dissolve) p else 1f
        transformOrigin = TransformOrigin.Center
        translationX = (origin.center.x - destination.center.x) * (1f - p)
        translationY = (origin.center.y - destination.center.y) * (1f - p)
        val start = origin.height / destination.height
        scaleX = start + (1f - start) * p
        scaleY = scaleX
    }

@Composable
private fun ProfileActions(
    modifier: Modifier = Modifier,
    type: String,
    callEnabled: Boolean = true,
    canAddContact: Boolean,
    addingContact: Boolean,
    expandedStyle: Boolean = false,
    row: Boolean = true,
    wide: Boolean = true,
    muted: Boolean = false,
    onChat: () -> Unit,
    onSound: () -> Unit,
    onCall: (() -> Unit)?,
    onVideoCall: (() -> Unit)?,
    onLeave: () -> Unit,
    onAddContact: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    /** Over the pulled-down photo: dark glass with white, as Telegram's buttons lie on the picture. */
    val containerColor = if (expandedStyle) cs.scrim.copy(alpha = 0.18f) else cs.surfaceContainerHigh
    val contentColor = if (expandedStyle) Color.White else cs.primary
    val labelColor = if (expandedStyle) Color.White else cs.onSurface
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (row) Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (type != "CHANNEL") {
                ProfileAction(
                    Symbols.chat_bubble,
                    stringResource(R.string.contact_profile_action_chat),
                    onChat,
                    Modifier.weight(1f),
                    containerColor,
                    contentColor,
                    labelColor,
                )
            }
            ProfileAction(
                if (muted) Symbols.notifications_off else Symbols.notifications,
                stringResource(if (muted) R.string.chat_info_action_muted else R.string.contact_profile_action_sound),
                onSound,
                Modifier.weight(1f),
                containerColor,
                contentColor,
                labelColor,
            )
            if (onCall != null) {
                ProfileAction(
                    Symbols.call,
                    stringResource(R.string.contact_profile_action_call),
                    { if (callEnabled) onCall() },
                    Modifier.weight(1f).graphicsLayer { alpha = if (callEnabled) 1f else 0.38f },
                    containerColor,
                    contentColor,
                    labelColor,
                )
            }
            if (onVideoCall != null) {
                ProfileAction(
                    Symbols.videocam,
                    stringResource(R.string.call_video_label),
                    { if (callEnabled) onVideoCall() },
                    Modifier.weight(1f).graphicsLayer { alpha = if (callEnabled) 1f else 0.38f },
                    containerColor,
                    contentColor,
                    labelColor,
                )
            }
            if (type != "DIALOG") {
                ProfileAction(
                    Symbols.exit_to_app,
                    stringResource(R.string.chat_info_action_leave),
                    onLeave,
                    Modifier.weight(1f),
                    containerColor,
                    contentColor,
                    labelColor,
                )
            }
        }
        if (wide && canAddContact) {
            WideProfileAction(
                containerColor = containerColor,
                contentColor = contentColor,
                labelColor = labelColor,
                icon = Symbols.person_add,
                label = stringResource(
                    if (addingContact) {
                        R.string.chat_info_adding_contact
                    } else {
                        R.string.contact_profile_action_add_contact
                    },
                ),
                onTap = onAddContact,
            )
        }
    }
}

@Composable
private fun WideProfileAction(
    icon: Int,
    label: String,
    onTap: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    labelColor: Color,
) {
    KometPill(
        color = containerColor,
        shape = RoundedCornerShape(16.dp),
        onTap = onTap,
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(icon, color = contentColor, size = 22.dp)
            Spacer(Modifier.width(8.dp))
            Text(label, color = labelColor, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ProfileAction(
    icon: Int,
    label: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color,
    contentColor: Color,
    labelColor: Color,
) {
    /**
     * Telegram's `ProfileActionsView`: a 54 dp tile, 16 dp corners, the 24 dp icon over an 11 sp
     * bold label (deviation: the original's are taller, 13 dp of padding round a 23 dp icon).
     */
    KometPill(
        color = containerColor,
        shape = RoundedCornerShape(16.dp),
        onTap = onTap,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            SymbolIcon(icon, color = contentColor, size = 24.dp)
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                color = labelColor,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.W600,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InfoCard(label: String, value: String, onQr: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    SelectionContainer {
        KometPill(
            color = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
            padding = PaddingValues(start = 16.dp, end = if (onQr == null) 16.dp else 4.dp, top = 13.dp, bottom = 13.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, color = cs.primary, fontSize = 12.sp, fontWeight = FontWeight.W600)
                    Spacer(Modifier.height(4.dp))
                    Text(value, color = cs.onSurface, fontSize = 15.sp, lineHeight = 20.sp)
                }
                if (onQr != null) {
                    IconButton(onClick = onQr) { SymbolIcon(Symbols.qr_code_2, color = cs.primary, size = 22.dp) }
                }
            }
        }
    }
}

@Composable
private fun RegisteredChannelRow() {
    val cs = MaterialTheme.colorScheme
    KometPill(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SymbolIcon(Symbols.verified_user, color = cs.primary, size = 22.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.channel_registered), color = cs.onSurface, fontSize = 15.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun SettingsRow(label: String, icon: Int = Symbols.settings, value: String? = null, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    KometPill(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
        onTap = onTap,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SymbolIcon(icon, color = cs.onSurfaceVariant, size = 22.dp)
            Spacer(Modifier.width(16.dp))
            Text(label, color = cs.onSurface, fontSize = 16.sp, modifier = Modifier.weight(1f))
            if (value != null) {
                Text(value, color = cs.onSurfaceVariant, fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
            }
            SymbolIcon(Symbols.chevron_right, color = cs.outline, size = 20.dp)
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    val cs = MaterialTheme.colorScheme
    Text(
        text = title,
        color = cs.primary,
        fontSize = 13.sp,
        fontWeight = FontWeight.W600,
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 8.dp),
    )
}

@Composable
private fun AddMemberRow(modifier: Modifier, onAdd: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onAdd)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(44.dp).background(cs.primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            SymbolIcon(Symbols.person_add, color = cs.primary, size = 22.dp)
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = stringResource(R.string.chat_info_add_member),
            color = cs.primary,
            fontSize = 15.sp,
            fontWeight = FontWeight.W600,
        )
    }
}

@Composable
private fun MemberTile(
    member: ChatMemberInfo,
    onMember: (ChatMemberInfo) -> Unit,
    onRemove: ((ChatMemberInfo) -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    val profile = member.profile
    val myId = LocalAccountSession.current.accountId
    val enabled = profile.id != myId && !profile.deleted
    val displayName = profile.name ?: stringResource(R.string.user_placeholder_name, profile.id)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (enabled) it.clickable { onMember(member) } else it }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(displayName, size = 44.dp, avatarUrl = profile.avatarUrl)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = displayName,
                    color = cs.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.W600,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (profile.verified) {
                    Spacer(Modifier.width(4.dp))
                    SymbolIcon(Symbols.verified, color = cs.primary, size = 15.dp, fill = true)
                }
            }
            Text(
                text = memberSubtitle(member),
                color = cs.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val role = when {
            member.owner -> stringResource(R.string.chat_info_role_owner)
            member.admin -> stringResource(R.string.chat_info_role_admin)
            else -> null
        }
        if (role != null) {
            Text(role, color = cs.primary, fontSize = 12.sp)
        }
        if (onRemove != null) {
            Box {
                var menuOpen by remember { mutableStateOf(false) }
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp)) {
                    SymbolIcon(Symbols.more_horiz, color = cs.onSurfaceVariant, size = 22.dp)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = cs.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    ChatInfoMenuItem(Symbols.delete, stringResource(R.string.follower_remove), cs.error) {
                        menuOpen = false
                        onRemove(member)
                    }
                }
            }
        }
    }
}

/**
 * A dialog has no member count worth showing, so it stays blank until the real presence
 * arrives rather than flashing "2 members" first. Groups and channels can show the count
 * straight away, but each with its own wording.
 */
@Composable
private fun profileSubtitle(
    details: ChatInfoDetails?,
    type: String,
    peerId: Long?,
    fallbackCount: Int,
): String {
    val resolvedType = details?.type ?: type
    if (resolvedType == "DIALOG") {
        details?.peer?.let { return contactStatus(it) }
        val contacts = LocalAccountSession.current.contacts
        if (peerId != null && contacts.knownBot(peerId) == true) return stringResource(R.string.contact_profile_bot)
        val cached = peerId?.let { contacts.presenceOf(it) }
            ?: return ""
        return presenceStatus(cached.status, cached.seen)
    }
    val count = details?.participantsCount ?: fallbackCount
    if (count <= 0) return ""
    val plural = if (resolvedType == "CHANNEL") {
        R.plurals.chat_subscribers_count
    } else {
        R.plurals.chat_members_count
    }
    return pluralStringResource(plural, count, count)
}

@Composable
private fun memberSubtitle(member: ChatMemberInfo): String {
    val profile = member.profile
    val recently = stringResource(R.string.contact_profile_recently_active)
    return when {
        profile.id == LocalAccountSession.current.accountId ->
            stringResource(R.string.playback_pill_you)
        profile.deleted -> stringResource(R.string.user_deleted_account)
        else -> contactStatus(profile).ifEmpty { recently }
    }
}

@Composable
private fun contactStatus(profile: ContactProfileInfo): String = when {
    profile.deleted -> stringResource(R.string.user_deleted_account)
    profile.bot -> stringResource(R.string.contact_profile_bot)
    else -> presenceStatus(profile.presenceStatus, profile.seenTime)
}

@Composable
private fun presenceStatus(status: Int, seenTime: Long): String = when {
    status == 1 -> stringResource(R.string.devices_online_status)
    status == 2 || status == 3 -> stringResource(R.string.contact_profile_recently_active)
    seenTime > 0 -> formatLastSeen(seenTime)
    else -> ""
}

private fun String.withAtPrefix(): String = when {
    startsWith("@") || contains("://") -> this
    else -> "@$this"
}
