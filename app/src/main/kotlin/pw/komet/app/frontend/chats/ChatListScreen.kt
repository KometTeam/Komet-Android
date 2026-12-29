package pw.komet.app.frontend.chats

import pw.komet.app.frontend.widgets.TraceScroll
import pw.komet.app.data.stories.StoryPreview
import pw.komet.app.frontend.stories.FoldRoom
import pw.komet.app.frontend.stories.StoriesFoldGeometry
import pw.komet.app.frontend.stories.StoriesFoldLayer
import pw.komet.app.frontend.stories.rememberFoldingStories
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import pw.komet.app.frontend.stories.StoriesRow
import pw.komet.app.frontend.stories.storyRowHeight
import pw.komet.app.frontend.stories.StoryRowActions
import pw.komet.app.frontend.stories.openStories
import pw.komet.app.frontend.stories.rememberCreateStory
import pw.komet.app.frontend.stories.rowRings
import pw.komet.app.frontend.stories.storyRing
import pw.komet.app.frontend.chats.info.ChatInfoScreen
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.heightIn
import pw.komet.app.data.downloads.FileDownloads
import pw.komet.app.frontend.widgets.SavedMessagesAvatar
import pw.komet.app.ui.theme.AvatarFill
import pw.komet.app.frontend.widgets.avatarFill
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import pw.komet.app.frontend.widgets.Haptics
import androidx.compose.foundation.background
import pw.komet.app.frontend.chats.chat.note.NotePlaybackPill
import pw.komet.app.frontend.calls.call.CallBar
import pw.komet.app.frontend.chats.chat.note.openNote
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.flow.drop
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.snapshotFlow
import pw.komet.app.core.config.ChatPreferences
import kotlin.math.roundToInt
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.geometry.Offset
import pw.komet.app.frontend.lock.ArchiveGate
import pw.komet.app.frontend.lock.ArchiveLockBadge
import pw.komet.app.frontend.lock.pressOrigin
import pw.komet.app.frontend.lock.rememberArchiveGate
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pw.komet.app.data.chats.ChatActivityKind
import pw.komet.app.frontend.widgets.TypingDots
import pw.komet.app.R
import pw.komet.app.frontend.downloads.DownloadsScreen
import pw.komet.app.frontend.chats.chat.MessageTarget
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.chats.folders.FolderEditSheet
import pw.komet.app.backend.protocol.ChatFolderPayload
import pw.komet.app.data.chats.FolderDraft
import pw.komet.app.data.chats.ChatActivity
import pw.komet.app.data.chats.ALL_CHATS_FOLDER_ID
import pw.komet.app.data.chats.ChatFolder
import pw.komet.app.data.chats.ChatPreview
import pw.komet.app.data.chats.MessagePreview
import pw.komet.app.data.chats.OwnStatus
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.ChatScreen
import pw.komet.app.frontend.widgets.EmptyState
import pw.komet.app.frontend.widgets.LoadingState
import pw.komet.app.ui.format.formatChatListTime
import pw.komet.app.frontend.chats.search.SearchScreen
import pw.komet.app.frontend.widgets.EncryptionLockBadge
import pw.komet.app.frontend.widgets.KometPill
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalScreenHidden
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import pw.komet.app.frontend.widgets.DeliveryStatusIcon
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.LocalShowNotification

private val OnlineGreen = Color(0xFF2EC36B)

@Composable
fun ChatListScreen(
    bottomContentPadding: androidx.compose.ui.unit.Dp,
    onFolderChange: () -> Unit = {},
    onMenu: (() -> Unit)? = null,
    menuProgress: () -> Float = { 0f },
    onOpenCalls: (() -> Unit)? = null,
    onOpenContacts: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val navigator = LocalScreenNavigator.current
    val viewModel = viewModel { ChatListViewModel(account) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activities = account.activity.activities.collectAsStateWithLifecycle()
    val archiveGate = rememberArchiveGate()

    fun openChat(chatId: Long) {
        navigator?.push("Chat") { ChatScreen(chatId = chatId, onBack = { navigator.pop() }) }
    }

    val selection = remember { ChatSelectionState() }
    var editingFolder by remember { mutableStateOf<FolderDraft?>(null) }
    var deletingFolder by remember { mutableStateOf<ChatFolderPayload?>(null) }
    val actions = rememberChatListActions()

    fun tapChat(chatId: Long) {
        if (selection.active) selection.toggle(chatId) else openChat(chatId)
    }
    var previewing by remember { mutableStateOf<Long?>(null) }
    previewing?.let { chatId ->
        ChatPreviewCard(
            chat = state.chatsByFolder[ALL_CHATS_FOLDER_ID]?.firstOrNull { it.id == chatId },
            onOpen = { openChat(chatId) },
            onDismiss = { previewing = null },
        )
    }

    val folders = state.folders
    var selectedFolderId by rememberSaveable { mutableStateOf("") }
    val pagerState = rememberPagerState(pageCount = { folders.size.coerceAtLeast(1) })
    var switchingByTap by remember { mutableStateOf(false) }

    LaunchedEffect(folders) {
        if (folders.none { it.id == selectedFolderId }) {
            selectedFolderId = folders.firstOrNull()?.id.orEmpty()
        }
    }
    val folderChanged by rememberUpdatedState(onFolderChange)
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.targetPage }.drop(1).collect { folderChanged() }
    }
    LaunchedEffect(pagerState, folders) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            if (!switchingByTap) folders.getOrNull(page)?.let { selectedFolderId = it.id }
        }
    }

    val density = LocalDensity.current
    val view = LocalView.current
    val archivePull = remember { ArchivePullState(density, scope, view) }
    val archiveOnPull = ChatPreferences[ChatPreferences.Flag.ARCHIVE_ON_PULL]
    val archiveEmpty = state.archived.isEmpty()
    val showArchiveRow by rememberUpdatedState(!archiveEmpty && (!archiveOnPull || archivePull.revealed))
    LaunchedEffect(archiveOnPull, archiveEmpty, selection.active) {
        if (!archiveOnPull || archiveEmpty || selection.active) archivePull.hide()
    }
    val pullMeasurer = rememberTextMeasurer()
    val pullLabel = stringResource(R.string.chat_list_archive_pull)
    val releaseLabel = stringResource(R.string.chat_list_archive_release)
    val stories by account.stories.state.collectAsStateWithLifecycle()
    val storyRings = remember(stories, account.accountId) { stories.rowRings(account.accountId) }
    val storiesHeight = storyRowHeight()
    val storiesPx = with(density) { storiesHeight.toPx() }
    val showHeaderSearch = onOpenSettings == null
    val searchHeight = if (showHeaderSearch) 55.dp else 0.dp
    val foldersHeight = if (folders.size > 1) 38.dp + folderTextGrowth() else 0.dp
    val searchPx = with(density) { searchHeight.toPx() }
    val maxCollapse = searchPx + storiesPx
    fun openStory(ring: StoryPreview) {
        navigator?.openStories(account.accountId, storyRings, ring)
    }
    val hiddenNotice = stringResource(R.string.story_author_hidden)
    val actionFailed = stringResource(R.string.story_action_failed)
    val createStory = rememberCreateStory()
    val storyActions = remember(account, navigator, hiddenNotice, actionFailed, showNotification, createStory) {
        StoryRowActions(
            onCreate = createStory,
            onOpen = { ring -> navigator?.openStories(account.accountId, account.stories.state.value.rowRings(account.accountId), ring) },
            onWrite = { owner -> navigator?.push("Chat") { ChatScreen(chatId = owner xor account.accountId, onBack = { navigator.pop() }) } },
            onProfile = { owner -> navigator?.push("ChatInfo") { ChatInfoScreen(chatId = owner xor account.accountId, onBack = { navigator.pop() }) } },
            onHide = { owner ->
                account.scope.launch {
                    showNotification(if (account.stories.setAuthorHidden(owner, true)) hiddenNotice else actionFailed)
                }
            },
        )
    }
    val shadowSlack = with(density) { 5.dp.toPx() }
    val listStateCache = remember { HashMap<String, LazyListState>() }
    val listStates = remember(folders) {
        folders.associate { folder -> folder.id to listStateCache.getOrPut(folder.id) { LazyListState() } }
    }
    fun listStateOf(page: Int): LazyListState? {
        val folder = folders.getOrNull(page) ?: return null
        val hasArchiveRow = folder.isAllChats && showArchiveRow
        if (!state.loading && state.chatsByFolder[folder.id].isNullOrEmpty() && !hasArchiveRow) return null
        return listStates[folder.id]
    }
    fun rowKeyAt(page: Int, index: Int): Any? {
        val folder = folders.getOrNull(page) ?: return null
        val archive = folder.isAllChats && showArchiveRow
        if (archive && index == 0) return "archive"
        val chats = state.chatsByFolder[folder.id].orEmpty()
        val at = if (archive) index - 1 else index
        val pinned = chats.count { it.isPinned }
        val separator = pinned > 0 && pinned < chats.size
        return when {
            separator && at == pinned -> "pinned-separator"
            separator && at > pinned -> chats.getOrNull(at - 1)?.id
            else -> chats.getOrNull(at)?.id
        }
    }
    val storiesFold = storiesPx.roundToInt()
    remember(storiesFold, listStates) {
        if (storiesFold > 0) {
            Snapshot.withoutReadObservation {
                listStates.values.forEach { list ->
                    if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0, storiesFold)
                }
            }
        }
    }

    val scrollCollapse by remember(folders, maxCollapse) {
        derivedStateOf {
            val page = pagerState.currentPage
            val fraction = pagerState.currentPageOffsetFraction
            val here = listStateOf(page)?.headerCollapse(maxCollapse) { rowKeyAt(page, it) } ?: 0f
            if (fraction == 0f) return@derivedStateOf here
            val nextPage = page + if (fraction > 0f) 1 else -1
            if (nextPage !in folders.indices) return@derivedStateOf here
            val there = listStateOf(nextPage)?.headerCollapse(maxCollapse) { rowKeyAt(nextPage, it) } ?: 0f
            here + (there - here) * abs(fraction)
        }
    }
    val actionMode by rememberActionModeProgress(selection)
    val foldGeometry = remember { StoriesFoldGeometry() }
    val storyRowState = rememberLazyListState()
    val foldingStories = rememberFoldingStories(storyRings, storyRowState)
    fun headerCollapsed(): Float = scrollCollapse + (maxCollapse - scrollCollapse) * actionMode
    val storiesExpanded by remember(folders, maxCollapse) { derivedStateOf { headerCollapsed() <= 0.5f } }
    val hiddenScreen = LocalScreenHidden.current
    LaunchedEffect(account, storyRowState, hiddenScreen, folders, maxCollapse) {
        snapshotFlow {
            val layout = storyRowState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (!hiddenScreen.value && headerCollapsed() <= 0.5f && last >= 0 && last >= layout.totalItemsCount - 3) {
                stories.feedCursor
            } else null
        }.collect { cursor -> if (cursor != null) account.stories.loadMoreFeed(cursor) }
    }
    fun foldProgress(): Float = if (storiesPx <= 0f) 0f else (headerCollapsed() / storiesPx).coerceIn(0f, 1f)
    var lift by remember { mutableFloatStateOf(0f) }
    var compact by remember { mutableStateOf(false) }
    LaunchedEffect(selection.active) {
        val list = listStateOf(pagerState.currentPage)
        if (selection.active) {
            lift = maxCollapse - scrollCollapse
            snapshotFlow { actionMode }.first { it >= 1f }
            compact = true
            list?.shiftBy(-(maxCollapse - lift).roundToInt())
        } else if (compact) {
            compact = false
            lift = 0f
            list?.shiftBy(maxCollapse.roundToInt())
        }
    }
    val shadowVisible by remember(folders, maxCollapse) {
        derivedStateOf {
            val page = pagerState.currentPage
            listStateOf(page)?.scrolledUnderHeader(maxCollapse, shadowSlack) { rowKeyAt(page, it) } == true
        }
    }
    val shadowAlpha by headerShadowAlpha(shadowVisible)
    fun openSearch() {
        navigator?.push("Search") { SearchScreen(onBack = { navigator.pop() }) }
    }
    fun openDownloads() {
        navigator?.push("Downloads") {
            DownloadsScreen(
                onBack = { navigator.pop() },
                onGoToMessage = { record ->
                    navigator.replaceTop("Chat") {
                        ChatScreen(
                            chatId = record.chatId,
                            onBack = { navigator.pop() },
                            openAt = MessageTarget(record.messageId, record.messageTime),
                        )
                    }
                },
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(cs.surface)) {
        ChatListActionBar(
            selection = selection,
            chats = if (selection.active) remember(state.chatsByFolder) {
                state.chatsByFolder.values.flatten().distinctBy { it.id }
            } else emptyList(),
            archiveMode = false,
            modifier = Modifier.fillMaxWidth().height(56.dp).onGloballyPositioned { foldGeometry.barCenterY = it.boundsInRoot().center.y },
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(start = if (onMenu != null) 10.dp else 26.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onMenu != null) {
                    IconButton(onClick = onMenu) { pw.komet.app.frontend.widgets.MenuArrowIcon(menuProgress, color = cs.onSurface) }
                    Spacer(Modifier.width(4.dp))
                }
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                ConnectionTitle(
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f, fill = false).onGloballyPositioned { foldGeometry.titleEnd = it.boundsInRoot().right },
                )
                FoldRoom(foldingStories) { foldProgress() * (1f - actionMode) }
                }
                if (showHeaderSearch) {
                    val searchGone by remember(folders, maxCollapse) { derivedStateOf { scrollCollapse >= maxCollapse - 0.5f } }
                    HeaderSearchButton(visible = searchGone && !selection.active, onClick = ::openSearch)
                }
                AnimatedVisibility(
                    visible = FileDownloads.active > 0,
                    enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.6f),
                    exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.6f),
                ) {
                    IconButton(onClick = ::openDownloads) {
                        SymbolIcon(Symbols.download_for_offline, color = cs.outline)
                    }
                }
                HeaderLockButton()
                Box {
                    var menuOpen by remember { mutableStateOf(false) }
                    val moreActions = stringResource(R.string.attach_sheet_more_actions)
                    IconButton(onClick = { menuOpen = true }) {
                        SymbolIcon(Symbols.more_vert, color = cs.outline, modifier = Modifier.clearAndSetSemantics { contentDescription = moreActions })
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = cs.surfaceContainerHigh,
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        OverflowMenuItem(Symbols.add_photo_alternate, stringResource(R.string.story_create_action)) {
                            menuOpen = false
                            createStory(null)
                        }
                        OverflowMenuItem(Symbols.bookmark, stringResource(R.string.chat_title_saved_messages)) {
                            menuOpen = false
                            openChat(0L)
                        }
                        OverflowMenuItem(Symbols.download_for_offline, stringResource(R.string.downloads_title)) {
                            menuOpen = false
                            openDownloads()
                        }
                        onOpenContacts?.let { open ->
                            OverflowMenuItem(Symbols.person_pin, stringResource(R.string.contacts_title)) {
                                menuOpen = false
                                open()
                            }
                        }
                        onOpenCalls?.let { open ->
                            OverflowMenuItem(Symbols.call, stringResource(R.string.calls_title)) {
                                menuOpen = false
                                open()
                            }
                        }
                        onOpenSettings?.let { open ->
                            OverflowMenuItem(Symbols.settings, stringResource(R.string.settings_title)) {
                                menuOpen = false
                                open()
                            }
                        }
                        OverflowMenuItem(Symbols.done_all, stringResource(R.string.chats_mark_all_read)) {
                            menuOpen = false
                            actions.readAll()
                        }
                    }
                }
            }
        }
        CallBar()
        NotePlaybackPill(
            onOpen = { track -> navigator?.openNote(track) },
            margin = PaddingValues(start = 20.dp, end = 20.dp, bottom = 6.dp),
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .onGloballyPositioned { foldGeometry.headerTop = it.positionInRoot().y },
        ) {
            val headerPadding = storiesHeight + searchHeight + foldersHeight
            val liftDp = with(density) { if (compact) searchHeight + storiesHeight else (lift * actionMode).toDp() }
            when {
                state.loading -> LoadingState(Modifier.fillMaxSize().padding(top = headerPadding))
                folders.isEmpty() -> EmptyState(
                    text = stringResource(R.string.chats_empty),
                    modifier = Modifier.fillMaxSize().padding(top = headerPadding),
                )
                else -> HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = !selection.active,
                ) { page ->
                    val folder = folders.getOrNull(page)
                    val chats = folder
                        ?.let { state.chatsByFolder[it.id] }
                        .orEmpty()
                    val archivePage = folder?.isAllChats == true && state.archived.isNotEmpty()
                    val pullable = archivePage && archiveOnPull && !selection.active
                    val archiveRow = folder?.isAllChats == true && showArchiveRow
                    if (chats.isEmpty() && !archiveRow) {
                        EmptyState(
                            text = stringResource(R.string.chats_empty),
                            modifier = Modifier.fillMaxSize().padding(top = headerPadding),
                        )
                        return@HorizontalPager
                    }
                    val listState = folder?.let { listStates[it.id] } ?: rememberLazyListState()
                    TraceScroll("Chats", listState)
                    SnapHeaderCollapse(listState, maxCollapse, enabled = !selection.active, keyAt = { rowKeyAt(page, it) }, stop = storiesPx)
                    val pinnedCount = remember(chats) { chats.count { it.isPinned } }
                    val hasSeparator = pinnedCount > 0 && pinnedCount < chats.size
                    if (pullable) {
                        archivePull.enabled = true
                        archivePull.onReveal { listState.requestScrollToItem(0) }
                        LaunchedEffect(listState, maxCollapse) {
                            snapshotFlow { archivePull.scrolledAway(listState, maxCollapse, rowKey = "archive") }
                                .collect { if (it) archivePull.hide() }
                        }
                    } else if (archivePage) {
                        archivePull.enabled = false
                    }
                    val topPad = headerPadding + 4.dp - liftDp
                    val topChat = chats.firstOrNull()?.id
                    remember(topChat) {
                        Snapshot.withoutReadObservation {
                            val atTop = listState.firstVisibleItemScrollOffset.let { it == 0 || it == storiesFold }
                            if (listState.firstVisibleItemIndex == 0 && atTop && !archiveRow) {
                                listState.requestScrollToItem(0, listState.firstVisibleItemScrollOffset)
                            }
                        }
                    }
                    Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .let { if (pullable) it.nestedScroll(archivePull.connection).graphicsLayer { translationY = archivePull.pull } else it },
                        contentPadding = PaddingValues(
                            top = headerPadding + 4.dp - liftDp,
                            bottom = bottomContentPadding,
                        ),
                    ) {
                        if (archiveRow) {
                            item(key = "archive") {
                                val pulled = archiveOnPull
                                val settling = pulled && archivePull.settling
                                Box {
                                    ArchiveEntry(
                                        unread = remember(state.archived) { state.archived.sumOf { it.unreadCount } },
                                        markedAsUnread = remember(state.archived) { state.archived.any { it.markedAsUnread } },
                                        accent = pulled,
                                        avatarVisible = !settling,
                                        onTap = { origin ->
                                            selection.clear()
                                            archiveGate.open(origin) { navigator?.push("Archive") { ArchiveScreen(onBack = { navigator.pop() }) } }
                                        },
                                    )
                                }
                            }
                        }
                        items(
                            count = chats.size + if (hasSeparator) 1 else 0,
                            key = { index ->
                                when {
                                    hasSeparator && index == pinnedCount -> "pinned-separator"
                                    hasSeparator && index > pinnedCount -> chats[index - 1].id
                                    else -> chats[index].id
                                }
                            },
                        ) { index ->
                            if (hasSeparator && index == pinnedCount) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    thickness = 0.5.dp,
                                    color = cs.outlineVariant.copy(alpha = 0.5f),
                                )
                            } else {
                                val chatIndex = if (hasSeparator && index > pinnedCount) index - 1 else index
                                val chat = chats[chatIndex]
                                val activity by remember(activities, chat.id) { derivedStateOf { activities.value[chat.id] } }
                                val ring = remember(stories, chat.peerId) {
                                    chat.peerId?.takeIf { it > 0 }?.let { stories.ring(it) }
                                }
                                ChatTile(
                                    chat = chat,
                                    storyRing = ring,
                                    onAvatarTap = ring?.let { r -> { if (!selection.active) openStory(r) else tapChat(chat.id) } },
                                    activity = activity,
                                    encrypted = chat.id in state.encryptedChats,
                                    selected = chat.id in selection,
                                    onLongPress = { selection.toggle(chat.id) },
                                    onAvatarLongPress = if (selection.active) null else ({ previewing = chat.id }),
                                ) { tapChat(chat.id) }
                            }
                        }
                    }
                    if (pullable && (!archivePull.revealed || archivePull.settling)) {
                        ArchivePullForeground(
                            archivePull,
                            pullMeasurer,
                            pullLabel,
                            releaseLabel,
                            Modifier
                                .fillMaxWidth()
                                .offset { IntOffset(0, topPad.roundToPx()) }
                                .layout { measurable, constraints ->
                                    val rowExtra = if (archivePull.revealed) ArchiveRowHeight.roundToPx() else 0
                                    val height = (archivePull.pull.roundToInt() + rowExtra).coerceAtLeast(0)
                                    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, height))
                                    layout(constraints.maxWidth, height) { placeable.place(0, 0) }
                                },
                        )
                    }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val collapse = scrollCollapse + (maxCollapse - scrollCollapse) * actionMode
                        translationY = -collapse
                    }
                    .background(cs.surface),
            ) {
                StoriesRow(
                    rings = storyRings,
                    actions = storyActions,
                    expanded = storiesExpanded,
                    state = storyRowState,
                    fold = ::foldProgress,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showHeaderSearch) {
                    Box(
                        modifier = Modifier
                            .height(searchHeight)
                            .graphicsLayer {
                                val collapse = scrollCollapse + (maxCollapse - scrollCollapse) * actionMode
                                alpha = (1f - (collapse - storiesPx) / searchPx).coerceIn(0f, 1f)
                            }
                            .padding(start = 20.dp, top = 3.dp, end = 20.dp, bottom = 8.dp),
                    ) {
                        KometPill(
                            color = cs.surfaceContainerHighest,
                            shape = RoundedCornerShape(50),
                            onTap = ::openSearch,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.height(44.dp).padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SymbolIcon(Symbols.search, color = cs.outline, size = 20.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.chat_info_members_search_hint),
                                    color = cs.outline,
                                    fontSize = 15.sp,
                                )
                            }
                        }
                    }
                }
                if (folders.size > 1) {
                    Box(Modifier.height(foldersHeight)) {
                        FolderBar(
                            folders = folders,
                            selectedFolderId = selectedFolderId,
                            onSelect = { index ->
                                if (selection.active) return@FolderBar
                                selectedFolderId = folders[index].id
                                scope.launch {
                                    switchingByTap = true
                                    try {
                                        val current = pagerState.currentPage
                                        if (abs(index - current) > 1) {
                                            pagerState.scrollToPage(if (index > current) index - 1 else index + 1)
                                        }
                                        pagerState.animateScrollToPage(index)
                                    } finally {
                                        switchingByTap = false
                                    }
                                }
                            },
                            menu = { folder, close ->
                                val payload = account.folders.editable().firstOrNull { it.resolvedId == folder.id }
                                val draft = payload?.let(account.folders::draftOf)
                                if (draft != null && (draft.canEditTitle || draft.canEditFilters)) {
                                    OverflowMenuItem(Symbols.edit, stringResource(R.string.msg_actions_edit)) {
                                        close()
                                        editingFolder = draft
                                    }
                                }
                                OverflowMenuItem(Symbols.create_new_folder, stringResource(R.string.folder_action_new_folder)) {
                                    close()
                                    editingFolder = FolderDraft.empty()
                                }
                                if (draft != null && draft.canDelete) {
                                    OverflowMenuItem(Symbols.delete, stringResource(R.string.msg_actions_delete)) {
                                        close()
                                        deletingFolder = payload
                                    }
                                }
                            },
                        )
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.graphicsLayer { alpha = shadowAlpha },
                    thickness = 0.5.dp,
                    color = cs.outlineVariant,
                )
            }
        }
    }
    StoriesFoldLayer(
        stories = foldingStories,
        geometry = foldGeometry,
        collapse = { headerCollapsed().coerceAtMost(storiesPx) },
        rowHeight = storiesPx,
        fade = { actionMode },
        onStackTap = { scope.launch { listStateOf(pagerState.currentPage)?.animateScrollToItem(0) } },
    )
    }
    editingFolder?.let { draft -> FolderEditSheet(initial = draft, onDismiss = { editingFolder = null }) }
    deletingFolder?.let { folder ->
        val deleteFailed = stringResource(R.string.folder_action_delete_failed)
        ConfirmCard(
            title = stringResource(R.string.folder_edit_delete_folder),
            message = stringResource(R.string.folder_action_delete_confirm, folder.title.orEmpty().trim()),
            confirmLabel = stringResource(R.string.msg_actions_delete),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                deletingFolder = null
                scope.launch { if (account.folders.delete(folder.resolvedId) != null) showNotification(deleteFailed) }
            },
            onDismiss = { deletingFolder = null },
        )
    }
    ArchiveGate(archiveGate)
}

/** `_buildArchiveEntry`: a 60 dp row on top of the all-chats page, only while the archive has chats. */
@Composable
private fun ArchiveEntry(
    unread: Int,
    markedAsUnread: Boolean,
    onTap: (Offset?) -> Unit,
    accent: Boolean = false,
    avatarVisible: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    var origin by remember { mutableStateOf<Offset?>(null) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .pressOrigin { origin = it }
            .clickable { onTap(origin) }
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .graphicsLayer { alpha = if (avatarVisible) 1f else 0f }
                .background(if (accent) cs.primary else cs.surfaceContainerHighest, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            SymbolIcon(Symbols.archive, color = if (accent) cs.onPrimary else cs.onSurfaceVariant, size = 24.dp, weight = 500)
        }
        Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.chat_list_archive),
                color = cs.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.W600,
            )
            ArchiveLockBadge()
        }
        if (unread > 0) {
            Box(
                modifier = Modifier
                    .height(24.dp)
                    .background(cs.primary, RoundedCornerShape(12.dp))
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(unread.toString(), color = cs.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.W600)
            }
            Spacer(Modifier.width(8.dp))
        } else if (markedAsUnread) {
            UnreadDot(cs.primary)
            Spacer(Modifier.width(8.dp))
        }
        SymbolIcon(Symbols.chevron_right, color = cs.outline, size = 20.dp)
    }
}

@Composable
private fun FolderBar(
    folders: List<ChatFolder>,
    selectedFolderId: String,
    onSelect: (Int) -> Unit,
    menu: @Composable ColumnScope.(folder: ChatFolder, close: () -> Unit) -> Unit,
) {
    val selectedIndex = folders.indexOfFirst { it.id == selectedFolderId }.coerceAtLeast(0)
    BoxWithConstraints(Modifier.fillMaxWidth().height(34.dp + folderTextGrowth())) {
        val available = maxWidth - 40.dp
        val minWidth = 80.dp
        val needsScroll = (minWidth * folders.size + 8.dp * (folders.size - 1)) > available

        if (needsScroll) {
            val listState = rememberLazyListState()
            LaunchedEffect(selectedIndex) {
                if (listState.layoutInfo.visibleItemsInfo.none { it.index == selectedIndex }) {
                    listState.animateScrollToItem(selectedIndex)
                }
                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
                if (item != null) {
                    val viewport = listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset
                    listState.animateScrollBy((item.offset - (viewport - item.size) / 2).toFloat())
                }
            }
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(folders) { index, folder ->
                    FolderChip(
                        title = folder.displayTitle(),
                        isSelected = selectedFolderId == folder.id,
                        onTap = { onSelect(index) },
                        menu = { close -> menu(folder, close) },
                    )
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp)) {
                folders.forEachIndexed { index, folder ->
                    if (index > 0) Spacer(Modifier.width(8.dp))
                    FolderChip(
                        title = folder.displayTitle(),
                        isSelected = selectedFolderId == folder.id,
                        onTap = { onSelect(index) },
                        menu = { close -> menu(folder, close) },
                        modifier = Modifier.weight(1f),
                        fill = true,
                    )
                }
            }
        }
    }
}

/**
 * How much taller a folder chip's line is than at 100 %: the bar's height is part of the header's
 * arithmetic, and at the largest text size the chips were cut top and bottom.
 */
@Composable
private fun folderTextGrowth(): Dp = (FolderChipLine * (LocalDensity.current.fontScale - 1f)).coerceAtLeast(0.dp)

private val FolderChipLine = 18.dp

@Composable
private fun FolderChip(
    title: String,
    isSelected: Boolean,
    onTap: () -> Unit,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalView.current
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        KometPill(
            color = if (isSelected) cs.primaryContainer else cs.surfaceContainerHigh,
            shape = RoundedCornerShape(50),
            padding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            onTap = onTap,
            onLongPress = {
                Haptics.longPress(haptics)
                menuOpen = true
            },
            modifier = if (fill) Modifier.fillMaxWidth() else Modifier,
        ) {
            Box(
                modifier = if (fill) Modifier.fillMaxWidth() else Modifier,
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = title,
                    color = if (isSelected) cs.onPrimaryContainer else cs.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.W500,
                    maxLines = 1,
                )
            }
        }
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            containerColor = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp),
        ) {
            menu { menuOpen = false }
        }
    }
}

@Composable
internal fun OverflowMenuItem(icon: Int, title: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    DropdownMenuItem(
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymbolIcon(icon, color = cs.onSurface, size = 20.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    color = cs.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.W500,
                )
            }
        },
        onClick = onClick,
        colors = MenuDefaults.itemColors(),
    )
}

@Composable
private fun ChatFolder.displayTitle(): String =
    if (isAllChats) stringResource(R.string.chat_folder_all_chats) else title

@Composable
fun ChatTile(
    chat: ChatPreview,
    activity: ChatActivity? = null,
    encrypted: Boolean = false,
    selected: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onAvatarLongPress: (() -> Unit)? = null,
    storyRing: StoryPreview? = null,
    onAvatarTap: (() -> Unit)? = null,
    onTap: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val name = chat.displayName()
    val haptics = LocalView.current
    val currentTap by rememberUpdatedState(onAvatarTap ?: onTap)
    val currentPreview by rememberUpdatedState(onAvatarLongPress)
    val avatarPress = if (onAvatarLongPress != null || onAvatarTap != null) {
        Modifier.pointerInput(onAvatarLongPress != null) {
            detectTapGestures(
                onTap = { currentTap() },
                onLongPress = if (onAvatarLongPress == null) null else ({
                    Haptics.medium(haptics)
                    currentPreview?.invoke()
                }),
            )
        }
    } else {
        Modifier
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) cs.primary.copy(alpha = 0.08f) else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress?.let { action ->
                    {
                        Haptics.longPress(haptics)
                        action()
                    }
                },
            )
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(avatarPress.storyRing(storyRing, cs.outlineVariant, cs.primary, stroke = 2.dp, outset = 3.dp)) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .avatarFill(name),
                contentAlignment = Alignment.Center,
            ) {
                if (chat.isSavedMessages) SavedMessagesAvatar(48.dp)
                Text(
                    text = if (chat.isSavedMessages) "" else name.firstOrNull()?.uppercase() ?: "?",
                    color = AvatarFill.Letter,
                    fontWeight = FontWeight.W600,
                    fontSize = 20.sp,
                )
                if (!chat.avatarUrl.isNullOrEmpty()) {
                    AsyncImage(
                        model = chat.avatarUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
            if (chat.isOnline) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(12.dp)
                        .background(OnlineGreen, CircleShape)
                        .border(2.dp, cs.surface, CircleShape),
                )
            }
            if (encrypted) {
                EncryptionLockBadge(
                    modifier = Modifier.align(Alignment.BottomStart),
                    size = 18.dp,
                )
            }
            if (chat.isChannel && !selected && !encrypted) {
                ChannelLiveBadge(chat.id, cs.surface, Modifier.matchParentSize())
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = selected,
                modifier = Modifier.align(Alignment.BottomEnd),
                enter = androidx.compose.animation.scaleIn(tween(160)) + androidx.compose.animation.fadeIn(tween(160)),
                exit = androidx.compose.animation.scaleOut(tween(160)) + androidx.compose.animation.fadeOut(tween(160)),
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .background(cs.primary, CircleShape)
                        .border(2.dp, cs.surface, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    SymbolIcon(Symbols.check, color = cs.onPrimary, size = 13.dp, weight = 700)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.padding(top = 5.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = name,
                        color = cs.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.W600,
                        lineHeight = 17.6.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (chat.isVerified) {
                        Spacer(Modifier.width(4.dp))
                        SymbolIcon(Symbols.verified, color = cs.primary, size = 16.dp, fill = true, weight = 600)
                    }
                }
                if (chat.isMuted) {
                    Spacer(Modifier.width(4.dp))
                    SymbolIcon(Symbols.notifications_off, color = cs.outlineVariant, size = 14.dp)
                }
                if (chat.isPinned) {
                    Spacer(Modifier.width(4.dp))
                    SymbolIcon(Symbols.keep, color = cs.outlineVariant, size = 14.dp)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatChatListTime(chat.lastMessageTime),
                    color = cs.outline,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                )
            }
            Row(
                modifier = Modifier.padding(bottom = 2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                PreviewLine(chat, activity, modifier = Modifier.weight(1f))
                if (chat.ownStatus != null && chat.draft == null) {
                    OwnStatusIcon(chat.ownStatus)
                }
                Spacer(Modifier.width(8.dp))
                if (chat.unreadCount > 0) {
                    Box(
                        modifier = Modifier
                            .background(
                                if (chat.isMuted) cs.surfaceContainerHighest else cs.primary,
                                RoundedCornerShape(10.dp),
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = chat.unreadCount.toString(),
                            color = if (chat.isMuted) cs.outline else cs.onPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.W600,
                            lineHeight = 12.1.sp,
                        )
                    }
                } else if (chat.markedAsUnread) {
                    UnreadDot(if (chat.isMuted) cs.outline else cs.primary, Modifier.align(Alignment.CenterVertically))
                }
            }
        }
    }
}

@Composable
private fun UnreadDot(color: Color, modifier: Modifier = Modifier) {
    val unread = stringResource(R.string.message_list_unread_messages)
    Badge(
        modifier = modifier.size(10.dp).clearAndSetSemantics { contentDescription = unread },
        containerColor = color,
    )
}

@Composable
fun ChatPreview.displayName(): String = title ?: stringResource(fallbackTitleResource)

internal val ChatPreview.fallbackTitleResource: Int
    get() = if (isSavedMessages) R.string.chat_title_saved_messages else R.string.chat_title_unknown

@Composable
private fun PreviewLine(
    chat: ChatPreview,
    activity: ChatActivity?,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    if (activity != null) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            if (activity.kind == ChatActivityKind.Typing) {
                TypingDots(cs.primary, Modifier.padding(end = 3.dp), height = 16.dp)
            }
            Text(
                text = chatActivityLabel(activity, withNames = false),
                color = cs.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.W500,
                lineHeight = 16.8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    if (chat.draft != null) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = cs.error)) {
                    append(stringResource(R.string.chat_draft_prefix))
                }
                withStyle(SpanStyle(color = cs.outline)) { append(chat.draft) }
            },
            fontSize = 14.sp,
            fontWeight = FontWeight.W400,
            fontStyle = FontStyle.Italic,
            lineHeight = 16.8.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
        return
    }
    val body = chat.preview.label()
    val sender = chat.senderName
    Text(
        text = if (sender != null && body.isNotEmpty()) "$sender: $body" else body,
        color = cs.outline,
        fontSize = 14.sp,
        fontWeight = FontWeight.W400,
        fontStyle = if (chat.preview is MessagePreview.Text) FontStyle.Normal else FontStyle.Italic,
        lineHeight = 16.8.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun OwnStatusIcon(status: OwnStatus) {
    val cs = MaterialTheme.colorScheme
    when (status) {
        OwnStatus.ERROR -> SymbolIcon(Symbols.error, color = Color(0xFFFF5252), size = 16.dp, fill = true, modifier = Modifier.padding(start = 6.dp))
        OwnStatus.SENDING, OwnStatus.READ, OwnStatus.SENT -> DeliveryStatusIcon(
            sending = status == OwnStatus.SENDING,
            double = status == OwnStatus.READ,
            color = if (status == OwnStatus.READ) cs.primary else cs.outline,
            size = 18.dp,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}
