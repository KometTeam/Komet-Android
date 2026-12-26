package pw.komet.app.frontend.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import pw.komet.app.backend.text
import pw.komet.app.R
import pw.komet.app.core.config.ChatPreferences
import pw.komet.app.core.config.ChatPreferences.Flag
import pw.komet.app.core.security.AppLock
import pw.komet.app.data.profile.PrivacySettings
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.chat.ReactionPicker
import pw.komet.app.frontend.chats.chat.stickers.StickerSettingsScreen
import pw.komet.app.frontend.chats.folders.FoldersSettingsContent
import pw.komet.app.frontend.lock.ArchiveGate
import pw.komet.app.frontend.lock.pressOrigin
import pw.komet.app.frontend.lock.rememberArchiveGate
import pw.komet.app.frontend.widgets.TraceScroll
import pw.komet.app.frontend.widgets.AnimojiGlyph
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

/**
 * The original's `ChatSettingsScreen`: two tabs under the bar, the chats' own settings and the
 * folders.
 */
@Composable
fun ChatSettingsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val pager = rememberPagerState { 2 }
    TraceScroll("ChatSettings", pager)
    val scope = rememberCoroutineScope()
    var keepFolders by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
            UnderlineTabs(
                labels = listOf(stringResource(R.string.chat_settings_tab_chats), stringResource(R.string.chat_settings_tab_folders)),
                pager = pager,
                onSelect = { scope.launch { pager.animateScrollToPage(it) } },
            )
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
                SymbolIcon(Symbols.arrow_back, color = cs.onSurface, size = 24.dp)
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = if (keepFolders) 1 else 0) { page ->
            if (page == 0) {
                ChatsSettingsPage()
            } else {
                // Keep folder edits and their in-flight operations alive after the first visit.
                if (!keepFolders) SideEffect { keepFolders = true }
                FoldersSettingsContent()
            }
        }
    }
}

/** The original's `UnderlineTabBar`: centred 17 sp tabs over a 3 dp rounded bar that follows the pager. */
@Composable
private fun UnderlineTabs(labels: List<String>, pager: PagerState, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    Box(Modifier.fillMaxHeight()) {
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { index, label ->
                Box(
                    Modifier
                        .fillMaxHeight()
                        .onPlaced { bounds[index] = it.positionInParent().x to it.size.width.toFloat() }
                        .clickable { onSelect(index) }
                        .padding(horizontal = TabPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (pager.currentPage == index) cs.primary else cs.onSurfaceVariant,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.W600,
                    )
                }
            }
        }
        Box(
            Modifier
                .matchParentSize()
                .wrapContentHeight(Alignment.Bottom)
                .height(3.dp)
                .graphicsLayer {
                    val position = pager.currentPage + pager.currentPageOffsetFraction
                    val from = position.toInt().coerceIn(0, labels.lastIndex)
                    val to = (from + 1).coerceAtMost(labels.lastIndex)
                    val fraction = position - from
                    val start = bounds[from] ?: return@graphicsLayer
                    val end = bounds[to] ?: start
                    val inset = TabPadding.toPx()
                    val x = lerp(start.first, end.first, fraction) + inset
                    val width = lerp(start.second, end.second, fraction) - 2 * inset
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    translationX = x
                    scaleX = width / size.width
                },
        ) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(3.dp)).background(cs.primary))
        }
    }
}

private val TabPadding = 16.dp

@Composable
private fun ChatsSettingsPage() {
    val navigator = LocalScreenNavigator.current
    val archiveLockOn by AppLock.archive.enabled.collectAsStateWithLifecycle()
    val archiveGate = rememberArchiveGate()
    var archiveOrigin by remember { mutableStateOf<Offset?>(null) }
    var pickingReaction by remember { mutableStateOf(false) }
    val account = LocalAccountSession.current
    val privacy by account.privacy.settings.collectAsStateWithLifecycle()
    val showNotification = LocalShowNotification.current
    val context = LocalContext.current
    val doubleTap = privacy.doubleTapReaction

    val scroll = rememberScrollState()
    TraceScroll("ChatSettings", scroll)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
    ) {
        SectionLabel(stringResource(R.string.chat_list_archive))
        SettingsCard {
            PreferenceToggle(Flag.ARCHIVE_ON_PULL, Symbols.archive, R.string.chat_settings_archive_on_pull, R.string.komet_settings_archive_on_pull_subtitle)
            SettingsDivider()
            SettingsToggleTile(
                icon = Symbols.unarchive,
                label = stringResource(R.string.chat_settings_return_from_archive),
                subtitle = stringResource(R.string.chat_settings_return_from_archive_subtitle),
                value = privacy.returnChatsFromArchive,
                onChanged = { on ->
                    account.scope.launch(Dispatchers.Main) {
                        account.privacy.updateLocally(mapOf(PrivacySettings.RETURN_CHATS_FROM_ARCHIVE to JsonPrimitive(on)))
                            ?.let { showNotification(it.text(context)) }
                    }
                },
            )
            SettingsDivider()
            SettingsNavTile(
                modifier = Modifier.pressOrigin { archiveOrigin = it },
                icon = Symbols.lock,
                label = stringResource(R.string.archive_lock_title),
                subtitle = stringResource(if (archiveLockOn) R.string.security_enabled_masc else R.string.security_disabled_masc),
                isLast = true,
                onTap = {
                    archiveGate.open(archiveOrigin) { navigator?.push("ArchiveLockSettings") { ArchiveLockSettingsScreen(onBack = { navigator.pop() }) } }
                },
            )
        }

        SectionLabel(stringResource(R.string.chat_settings_chat_list), top = 20.dp)
        SettingsCard {
            PreferenceToggle(Flag.HIDE_NAV_ON_SCROLL, Symbols.swipe_down, R.string.chat_settings_hide_nav_on_scroll, R.string.chat_settings_hide_nav_on_scroll_subtitle)
        }

        SectionLabel(stringResource(R.string.chat_settings_reactions_title), top = 20.dp)
        SettingsCard {
            SettingsNavTile(
                icon = Symbols.add_reaction,
                label = stringResource(R.string.chat_settings_double_tap_reaction),
                isLast = true,
                trailing = {
                    if (doubleTap == null) {
                        Text(stringResource(R.string.chat_settings_double_tap_reaction_off), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                    } else {
                        AnimojiGlyph(doubleTap, size = 26.dp)
                    }
                },
                onTap = { pickingReaction = true },
            )
        }

        SectionLabel(stringResource(R.string.sticker_panel_stickers_tab), top = 20.dp)
        SettingsCard {
            SettingsNavTile(
                icon = Symbols.sticky_note_2,
                label = stringResource(R.string.chat_settings_stickers),
                isLast = true,
                onTap = { navigator?.push("StickerSettings") { StickerSettingsScreen(onBack = { navigator.pop() }) } },
            )
        }

        SectionLabel(stringResource(R.string.chat_settings_auto_download_title), top = 20.dp)
        SettingsCard {
            PreferenceToggle(Flag.AUTO_DOWNLOAD_PHOTO, Symbols.image, R.string.chat_settings_auto_download_photo)
            SettingsDivider()
            PreferenceToggle(Flag.AUTO_DOWNLOAD_VIDEO, Symbols.videocam, R.string.chat_settings_auto_download_video)
            SettingsDivider()
            PreferenceToggle(Flag.AUTO_DOWNLOAD_VOICE, Symbols.mic, R.string.chat_settings_auto_download_voice)
            SettingsDivider()
            PreferenceToggle(Flag.AUTO_DOWNLOAD_VIDEO_NOTE, Symbols.radio_button_checked, R.string.chat_settings_auto_download_video_note)
        }

        SectionLabel(stringResource(R.string.chat_settings_autoplay_title), top = 20.dp)
        SettingsCard {
            PreferenceToggle(Flag.AUTOPLAY_VIDEO, Symbols.movie, R.string.chat_settings_autoplay_video, R.string.chat_settings_autoplay_video_hint)
            SettingsDivider()
            PreferenceToggle(Flag.AUTOPLAY_GIF, Symbols.gif_box, R.string.chat_settings_autoplay_gif)
            SettingsDivider()
            PreferenceToggle(Flag.AUTOPLAY_ANIMOJI, Symbols.emoji_emotions, R.string.chat_settings_autoplay_animoji)
            SettingsDivider()
            PreferenceToggle(Flag.AUTOPLAY_VIDEO_NOTE, Symbols.radio_button_checked, R.string.chat_settings_autoplay_video_note)
        }
    }

    ArchiveGate(archiveGate)
    if (pickingReaction) {
        DoubleTapReactionSheet(current = doubleTap, onDismiss = { pickingReaction = false })
    }
}

@Composable
private fun SectionLabel(text: String, top: Dp = 0.dp) {
    Text(
        text = text.uppercase(),
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = top, bottom = 8.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
        fontSize = 13.sp,
        fontWeight = FontWeight.W600,
        letterSpacing = 0.8.sp,
    )
}

@Composable
private fun PreferenceToggle(flag: Flag, icon: Int, label: Int, subtitle: Int? = null) {
    val value by ChatPreferences.state(flag)
    SettingsToggleTile(
        icon = icon,
        label = stringResource(label),
        subtitle = subtitle?.let { stringResource(it) },
        value = value,
        onChanged = { ChatPreferences.set(flag, it) },
    )
}

/**
 * The original's `_DoubleTapReactionSheet`: "don't react" above the server's reactions, at most
 * 62 % of the screen. The choice is the account's (CONFIG), shared with its other devices; it is
 * sent on the account's scope, since the sheet closes — and its own scope dies — at the tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DoubleTapReactionSheet(current: String?, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val failed = stringResource(R.string.chat_settings_double_tap_reaction_failed)
    val catalog by account.animoji.animojis.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { account.animoji.ensureLoaded() } }
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.62f

    fun pick(emoji: String?) {
        onDismiss()
        if (emoji == current) return
        account.scope.launch(Dispatchers.Main) {
            if (account.privacy.update(PrivacySettings.doubleTapChanges(emoji)) != null) showNotification(failed)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)) {
            Text(
                text = stringResource(R.string.chat_settings_double_tap_reaction),
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
            )
            Text(
                text = stringResource(R.string.chat_settings_double_tap_reaction_hint),
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
            )
            Row(
                Modifier
                    .padding(horizontal = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { pick(null) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SymbolIcon(Symbols.block, color = cs.onSurfaceVariant, size = 24.dp)
                Spacer(Modifier.width(16.dp))
                Text(
                    stringResource(R.string.chat_settings_double_tap_reaction_none),
                    modifier = Modifier.weight(1f),
                    color = cs.onSurface,
                    fontSize = 16.sp,
                )
                if (current == null) SymbolIcon(Symbols.check, color = cs.primary, size = 24.dp)
            }
            Box(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 200.dp)) {
                ReactionPicker(available = catalog.map { it.emoji }, onPick = { pick(it) }, selected = current)
            }
            Spacer(Modifier.size(8.dp))
        }
    }
}
