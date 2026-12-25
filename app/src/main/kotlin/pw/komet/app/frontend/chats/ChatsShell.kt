package pw.komet.app.frontend.chats

import pw.komet.app.frontend.widgets.pillNavWidth
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import pw.komet.app.core.diagnostics.FrameTracer
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import pw.komet.app.core.config.ChatPreferences
import pw.komet.app.frontend.settings.EditProfileScreen
import pw.komet.app.core.config.NavigationStyle
import pw.komet.app.core.config.AppearanceConfig
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.frontend.update.StartupUpdatePrompt
import pw.komet.app.frontend.widgets.KometPill
import pw.komet.app.ui.theme.LocalSurfaceTintPreview
import pw.komet.app.ui.theme.SurfaceTintPreviewTheme
import pw.komet.app.frontend.widgets.LocalScreenHidden
import pw.komet.app.frontend.widgets.RetainedScreenTheme
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.NavEaseOutQuint
import pw.komet.app.frontend.widgets.NavSwitchMillis
import pw.komet.app.frontend.widgets.PillNavItem
import pw.komet.app.frontend.stories.StoryDraftNavigatorHost
import pw.komet.app.frontend.widgets.SlidingPillNav
import pw.komet.app.frontend.widgets.rememberScreenNavigator
import pw.komet.app.frontend.calls.CallsScreen
import pw.komet.app.frontend.contacts.ContactsScreen
import pw.komet.app.frontend.chats.search.openSearchFromButton
import pw.komet.app.frontend.settings.SettingsScreen
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The bottom bar's sections in display order. Search opens over the selected section. */
private enum class ShellTab { Chats, Calls, Contacts, Settings }

private fun shownTabs(bottomSearch: Boolean): List<ShellTab> = ShellTab.entries.filter {
    when (it) {
        ShellTab.Calls -> AppearanceConfig.callsTab
        ShellTab.Contacts -> AppearanceConfig.contactsTab
        ShellTab.Settings -> !bottomSearch || AppearanceConfig.showSettingsTabWithSearch
        ShellTab.Chats -> true
    }
}

@Composable
private fun navItems(): List<PillNavItem> = listOf(
    PillNavItem(Symbols.chat_bubble, stringResource(R.string.chats_title), lottieAsset = "lottie/ic_chat.json"),
    PillNavItem(Symbols.call, stringResource(R.string.calls_title), lottieAsset = "lottie/ic_call.json"),
    PillNavItem(Symbols.person_pin, stringResource(R.string.contacts_title), lottieAsset = "lottie/ic_contacts.json"),
    PillNavItem(Symbols.settings, stringResource(R.string.settings_title), lottieAsset = "lottie/ic_settings.json"),
)

@Composable
fun ChatsShell(onLogout: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val allItems = navItems()
    val notPorted = stringResource(R.string.feature_not_ported)

    val menuMode = AppearanceConfig.navigation == NavigationStyle.SideMenu
    val searchInBar = !menuMode && AppearanceConfig.bottomSearch
    val wanted = shownTabs(searchInBar)
    /**
     * What the bar and the pages show; it follows [wanted] in one step, so a tab taken off while
     * another is open never shifts the open one for a frame — the open one stays open if it is
     * still there.
     */
    var tabs by remember { mutableStateOf(wanted) }
    val navItems = tabs.map { allItems[it.ordinal] }
    var navIndex by rememberSaveable { mutableIntStateOf(0) }
    if (navIndex > tabs.lastIndex) navIndex = 0
    var fabOpen by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf<CreateAction?>(null) }
    val navT = remember { Animatable(navIndex.toFloat()) }
    val showChatFab by remember { derivedStateOf { navT.value < 1f } }
    val navigator = rememberScreenNavigator()
    StartupUpdatePrompt()
    val visitedTabs = remember { mutableStateListOf(tabs[navIndex]) }

    var leavingTab by rememberSaveable { mutableIntStateOf(navIndex) }
    val navAutoHide = remember { NavAutoHide(scope) }
    val hideNavOnScroll by ChatPreferences.state(ChatPreferences.Flag.HIDE_NAV_ON_SCROLL)
    LaunchedEffect(hideNavOnScroll, fabOpen) { if (!hideNavOnScroll || fabOpen) navAutoHide.show() }
    var navHeight by remember { mutableIntStateOf(0) }
    val showIntermediate = !menuMode && AppearanceConfig.showIntermediateTabs && AppearanceConfig.motion
    // Compose an intermediate page when its edge comes into view.
    val visibleSlots by remember(showIntermediate) {
        derivedStateOf {
            if (showIntermediate) visibleTabSlots(navT.value, navIndex) else navIndex..navIndex
        }
    }
    val sideMenu = remember { SideMenuState(scope) }
    LaunchedEffect(menuMode) {
        if (menuMode) {
            navIndex = 0
            leavingTab = 0
            navT.snapTo(0f)
        } else {
            sideMenu.progress.snapTo(0f)
        }
    }

    LaunchedEffect(wanted) {
        if (wanted == tabs) return@LaunchedEffect
        val index = wanted.indexOf(tabs.getOrNull(navIndex)).coerceAtLeast(0)
        tabs = wanted
        navIndex = index
        leavingTab = index
        navT.snapTo(index.toFloat())
        if (wanted[index] !in visitedTabs) visitedTabs.add(wanted[index])
    }

    if (FrameTracer.status == FrameTracer.Status.Recording) {
        val route = navigator.stack.lastOrNull()?.screenName ?: tabs[navIndex].name
        SideEffect { FrameTracer.screen(route) }
    }

    fun selectTab(index: Int) {
        navAutoHide.show()
        if (index == navIndex && !navT.isRunning) return
        if (tabs[index] == ShellTab.Settings) fabOpen = false
        leavingTab = if (tabSlide(navT.value, leavingTab, navIndex) >= 0.5f) navIndex else leavingTab
        navIndex = index
        scope.launch { navT.animateTabSwitch(index, showIntermediate) }
    }

    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current

    val fabT = animateFloatAsState(
        targetValue = if (fabOpen) 1f else 0f,
        animationSpec = tween(220),
        label = "fabT",
    )

    val showFabScrim by remember { derivedStateOf { fabT.value > 0f } }

    BackHandler(enabled = fabOpen || navIndex != 0) {
        if (fabOpen) fabOpen = false else selectTab(0)
    }

    NotificationEntry(navigator)

    fun pushCalls() = navigator.push("Calls") {
        PushedSection { CallsScreen(bottomContentPadding = bottomInset + 24.dp, onBack = { navigator.pop() }) }
    }

    fun pushContacts() = navigator.push("Contacts") {
        PushedSection { ContactsScreen(bottomContentPadding = bottomInset + 24.dp, onBack = { navigator.pop() }) }
    }

    fun pushSettings() = navigator.push("Settings") {
        PushedSection {
            SettingsScreen(bottomContentPadding = bottomInset + 24.dp, onLogout = onLogout, onBack = { navigator.pop() })
        }
    }

    val account = pw.komet.app.frontend.LocalAccountSession.current
    fun openCreated(chatId: Long) {
        creating = null
        navigator.push("Chat") { pw.komet.app.frontend.chats.chat.ChatScreen(chatId = chatId, onBack = { navigator.pop() }) }
    }
    when (creating) {
        CreateAction.Group -> pw.komet.app.frontend.chats.create.CreateGroupSheet(
            onDismiss = { creating = null },
            onCreated = ::openCreated,
        )
        CreateAction.Channel -> pw.komet.app.frontend.chats.create.CreateChannelSheet(
            onDismiss = { creating = null },
            onCreated = ::openCreated,
        )
        CreateAction.Contact -> pw.komet.app.frontend.contacts.AddContactCard(
            onDismiss = { creating = null },
            onAdded = { added ->
                creating = null
                account.chats.rememberDialog(added.id, added.name, added.avatarUrl)
                navigator.pushProfile("ChatInfo") {
                    pw.komet.app.frontend.chats.info.ChatInfoScreen(
                        chatId = added.id xor account.accountId,
                        onBack = { navigator.pop() },
                    )
                }
            },
        )
        null -> Unit
    }

    val tintPreview = LocalSurfaceTintPreview.current
    CompositionLocalProvider(LocalScreenNavigator provides navigator) {
    Box(Modifier.fillMaxSize().drawBehind { drawRect(tintPreview?.value?.surface ?: cs.surface) }) {
    StoryDraftNavigatorHost(navigator) {
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        Box(Modifier.fillMaxSize().clipToBounds()) {
            val parentHidden = LocalScreenHidden.current
            tabs.forEachIndexed { slot, tab ->
                if (tab !in visitedTabs && slot !in visibleSlots) return@forEachIndexed
                key(tab) {
                    if (slot == navIndex && tab !in visitedTabs) {
                        SideEffect { visitedTabs.add(tab) }
                    }
                    val hidden = remember(parentHidden, slot, showIntermediate) {
                        derivedStateOf {
                            parentHidden.value || if (showIntermediate) {
                                abs(slot - navT.value) >= 1f
                            } else {
                                when (slot) {
                                    navIndex -> tabSlide(navT.value, leavingTab, navIndex) <= 0f
                                    leavingTab -> tabSlide(navT.value, leavingTab, navIndex) >= 1f
                                    else -> true
                                }
                            }
                        }
                    }
                    val page = if (showIntermediate) Modifier.scrollWithTabs(slot, navT)
                        else Modifier.tabPage(slot, navT, { leavingTab }, { navIndex })
                    val gestures = if (tab == ShellTab.Chats) {
                        (if (menuMode) Modifier.nestedScroll(sideMenu.connection) else Modifier)
                            .nestedScroll(navAutoHide.connection)
                    } else Modifier
                    Box(Modifier.fillMaxSize().then(page).then(gestures)) {
                        RetainedScreenTheme(hidden) {
                            when (tab) {
                                ShellTab.Chats -> ChatListScreen(
                                    bottomContentPadding = bottomInset + if (menuMode) 88.dp else 100.dp,
                                    onFolderChange = navAutoHide::show,
                                    onMenu = if (menuMode) sideMenu::open else null,
                                    menuProgress = { sideMenu.progress.value },
                                    onOpenCalls = if (menuMode || ShellTab.Calls in tabs) null else ::pushCalls,
                                    onOpenContacts = if (menuMode || ShellTab.Contacts in tabs) null else ::pushContacts,
                                    onOpenSettings = if (searchInBar) ::pushSettings else null,
                                )
                                ShellTab.Calls -> CallsScreen(bottomContentPadding = bottomInset + 100.dp)
                                ShellTab.Contacts -> ContactsScreen(bottomContentPadding = bottomInset + 100.dp, active = navIndex == slot)
                                ShellTab.Settings -> SettingsScreen(
                                    active = navIndex == slot,
                                    bottomContentPadding = bottomInset + 100.dp,
                                    onLogout = onLogout,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showFabScrim) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(Color.Black, alpha = fabT.value * 0.2f) }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { fabOpen = false },
            )
        }

        val fabBottom = if (menuMode) 20.dp else 90.dp
        if (menuMode) navAutoHide.distance = with(density) { (FabDrop + bottomInset).toPx() }
        if (showChatFab) {
            AnimatedVisibility(
                visible = fabOpen,
                enter = fadeIn(tween(160)) + scaleIn(tween(220), initialScale = 0.8f),
                exit = fadeOut(tween(160)) + scaleOut(tween(220), targetScale = 0.8f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = bottomInset + fabBottom + 74.dp)
                    .graphicsLayer { translationY = navAutoHide.progress.value * (FabDrop + bottomInset).toPx() },
            ) {
                FabMenu(
                    onSelect = { action ->
                        fabOpen = false
                        creating = action
                    },
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = bottomInset + fabBottom)
                    .graphicsLayer { translationY = navAutoHide.progress.value * (FabDrop + bottomInset).toPx() },
            ) {
                KometPill(
                    color = cs.primaryContainer,
                    shape = RoundedCornerShape(28.dp),
                    elevated = true,
                    onTap = { fabOpen = !fabOpen },
                ) {
                    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.graphicsLayer { rotationZ = fabT.value * 45f }) {
                            SymbolIcon(
                                codepoint = Symbols.add,
                                color = cs.onPrimaryContainer,
                                size = 28.dp,
                            )
                        }
                    }
                }
            }
        }

        if (!menuMode) {
            val barModifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInset + 10.dp)
                .onSizeChanged { navHeight = it.height }
                .graphicsLayer {
                    val away = navHeight + (bottomInset + NavShadowRoom).toPx()
                    navAutoHide.distance = away
                    translationY = navAutoHide.progress.value * away
                }
            BoxWithConstraints(
                barModifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                contentAlignment = Alignment.Center,
            ) {
                // SlidingPillNav adds 2 dp of padding on each side of its content.
                val searchSpace = if (searchInBar) SearchButtonSize + SearchButtonGap + 4.dp else 0.dp
                val available = (maxWidth - 20.dp - searchSpace).coerceAtLeast(0.dp)
                val navInnerWidth = if (AppearanceConfig.compactBar) pillNavWidth(navItems.size, available) else available
                SurfaceTintPreviewTheme(visible = !LocalScreenHidden.current.value) {
                    Row(horizontalArrangement = Arrangement.spacedBy(SearchButtonGap), verticalAlignment = Alignment.CenterVertically) {
                        SlidingPillNav(
                            items = navItems,
                            position = { navT.value },
                            selectedIcon = navIndex,
                            navInnerWidth = navInnerWidth,
                            onTap = ::selectTab,
                            modifier = Modifier.width(navInnerWidth + 4.dp),
                        )
                        if (searchInBar) BottomSearchButton { origin ->
                            fabOpen = false
                            navigator.openSearchFromButton(origin)
                        }
                    }
                }
            }
        }
    }
    if (menuMode) {
        SideMenuLayer(sideMenu) { item ->
            when (item) {
                SideMenuItem.Profile -> navigator.push("EditProfile") { EditProfileScreen(onBack = { navigator.pop() }) }
                SideMenuItem.NewChannel -> creating = CreateAction.Channel
                SideMenuItem.NewGroup -> creating = CreateAction.Group
                SideMenuItem.Calls -> pushCalls()
                SideMenuItem.Contacts -> pushContacts()
                SideMenuItem.Settings -> pushSettings()
                SideMenuItem.SavedMessages -> navigator.push("Chat") {
                    pw.komet.app.frontend.chats.chat.ChatScreen(chatId = 0L, onBack = { navigator.pop() })
                }
            }
        }
    }
    }
    }
    }
    }
}

private val SearchButtonSize = 64.dp
private val SearchButtonGap = 8.dp

@Composable
private fun BottomSearchButton(onSearch: (() -> Rect?) -> Unit) {
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val label = stringResource(R.string.chat_info_members_search_hint)
    Surface(
        modifier = Modifier.size(SearchButtonSize).onGloballyPositioned { coordinates = it },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        Box(
            Modifier.fillMaxSize().semantics { contentDescription = label }
                .clickable(interactionSource = null, indication = null, role = Role.Button) {
                    onSearch { coordinates?.takeIf { it.isAttached }?.boundsInRoot() }
                },
            contentAlignment = Alignment.Center,
        ) {
            SymbolIcon(Symbols.search, MaterialTheme.colorScheme.onSurface, Modifier.clearAndSetSemantics {}, size = 24.dp)
        }
    }
}

/** A tab's screen opened from the side menu: on the app's surface, below the status bar. */
@Composable
private fun PushedSection(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding()) { content() }
}

/** How far the button drops with the bar gone, past the screen's edge: its offset, size and shadow. */
private val FabDrop = 90.dp + 56.dp + 24.dp
private val NavShadowRoom = 24.dp

private enum class CreateAction { Group, Channel, Contact }

@Composable
private fun FabMenu(onSelect: (CreateAction) -> Unit) {
    Column(horizontalAlignment = Alignment.End) {
        FabMenuItem(Symbols.group_add, stringResource(R.string.chats_create_group)) { onSelect(CreateAction.Group) }
        Spacer(Modifier.height(4.dp))
        FabMenuItem(Symbols.campaign, stringResource(R.string.chats_create_channel)) { onSelect(CreateAction.Channel) }
        Spacer(Modifier.height(4.dp))
        FabMenuItem(Symbols.person_add, stringResource(R.string.chats_create_contact)) { onSelect(CreateAction.Contact) }
    }
}

@Composable
private fun FabMenuItem(icon: Int, title: String, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    KometPill(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(100),
        elevated = true,
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        onTap = onTap,
        modifier = Modifier.width(220.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SymbolIcon(codepoint = icon, color = cs.onSurface, size = 22.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                text = title,
                color = cs.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.W500,
            )
        }
    }
}

private fun visibleTabSlots(position: Float, target: Int): IntRange {
    val left = position.toInt()
    val right = ceil(position).toInt()
    return when {
        target > left -> left..(left + 1)
        target < right -> (right - 1)..right
        else -> left..right
    }
}

private suspend fun Animatable<Float, *>.animateTabSwitch(index: Int, showIntermediate: Boolean) {
    val target = index.toFloat()
    val extraPages = abs(target - value) - 1f
    when {
        !AppearanceConfig.motion -> snapTo(target)
        showIntermediate && extraPages > 0f -> {
            val duration = NavSwitchMillis + (120 * extraPages).roundToInt()
            animateTo(target, tween(duration, easing = FastOutSlowInEasing))
        }
        else -> animateTo(target, tween(NavSwitchMillis, easing = NavEaseOutQuint))
    }
}

private fun Modifier.scrollWithTabs(page: Int, position: Animatable<Float, *>) = graphicsLayer {
    val offset = page - position.value
    translationX = offset * size.width
    alpha = if (abs(offset) < 1f) 1f else 0f
}

/** Progress between the outgoing page and the destination for a direct switch. */
private fun tabSlide(position: Float, from: Int, to: Int): Float =
    if (from == to) 1f else ((position - from) / (to - from)).coerceIn(0f, 1f)

/**
 * Telegram's direct switch (`ViewPagerFixed.scrollToPosition`) places the destination beside
 * the outgoing page, and moves all other pages out of touch reach.
 */
private fun Modifier.tabPage(
    page: Int,
    position: Animatable<Float, *>,
    leaving: () -> Int,
    target: () -> Int,
): Modifier = graphicsLayer {
    val from = leaving()
    val to = target()
    if (page != from && page != to) {
        alpha = 0f
        translationX = 2f * size.width
    } else {
        val slide = tabSlide(position.value, from, to)
        val direction = if (to >= from) 1f else -1f
        alpha = 1f
        translationX = direction * (if (page == to) 1f - slide else -slide) * size.width
    }
}
