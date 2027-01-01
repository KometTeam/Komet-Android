package pw.komet.app.frontend.settings

import pw.komet.app.frontend.calls.call.CallBar
import pw.komet.app.frontend.auth.ProxySettingsSheet
import pw.komet.app.ui.theme.AvatarFill
import pw.komet.app.frontend.widgets.spoiler
import pw.komet.app.frontend.widgets.avatarFill
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import pw.komet.app.frontend.widgets.StopScrollWhenHidden
import pw.komet.app.frontend.widgets.TraceScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pw.komet.app.BuildConfig
import pw.komet.app.R
import pw.komet.app.data.webapp.EntryApp
import pw.komet.app.frontend.webapp.openEntryApp
import pw.komet.app.frontend.webapp.rememberDigitalIdOpener
import pw.komet.app.frontend.webapp.WebAppEntryPoint
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import pw.komet.app.frontend.update.UpdateSheet
import pw.komet.app.core.update.UpdateCheckStatus
import pw.komet.app.core.update.UpdateChecker
import pw.komet.app.core.update.AppUpdate
import androidx.compose.foundation.layout.PaddingValues
import pw.komet.app.frontend.chats.chat.note.openNote
import pw.komet.app.frontend.chats.chat.note.NotePlaybackPill
import pw.komet.app.frontend.chats.chat.wallpaper.ChatBackgroundScreen
import pw.komet.app.data.profile.UserProfile
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.stories.StoryArchiveScreen
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.core.diagnostics.FrameTracer
import pw.komet.app.frontend.widgets.ProfileQrSheet
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

private const val OnlineGreen = 0xFF4CAF50

@Composable
fun SettingsScreen(
    bottomContentPadding: androidx.compose.ui.unit.Dp,
    onLogout: () -> Unit,
    onBack: (() -> Unit)? = null,
    active: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val account = LocalAccountSession.current
    val showNotification = LocalShowNotification.current
    val viewModel = viewModel { SettingsViewModel(account) }
    val state by viewModel.state.collectAsStateWithLifecycle()

    var phoneVisible by remember(active) { mutableStateOf(false) }
    var debugVisible by remember(active) { mutableStateOf(false) }
    var secretTaps by remember(active) { mutableIntStateOf(0) }
    var showLogoutSheet by remember { mutableStateOf(false) }
    var showingQr by remember { mutableStateOf(false) }
    var showingProxy by remember { mutableStateOf(false) }
    val navigator = LocalScreenNavigator.current

    val notPortedFormat = stringResource(R.string.feature_not_ported_named)
    val notPorted: (String) -> Unit = { showNotification(notPortedFormat.format(it)) }

    LaunchedEffect(secretTaps) {
        if (secretTaps == 0) return@LaunchedEffect
        delay(2000)
        secretTaps = 0
    }

    val scroll = rememberScrollState()
    StopScrollWhenHidden(scroll)
    TraceScroll("Settings", scroll)
    Column(
        Modifier
            .fillMaxSize()
            .background(cs.surface)
            .verticalScroll(scroll),
    ) {
        ProfileHeader(
            profile = state.profile,
            online = state.online,
            phoneVisible = phoneVisible,
            onTogglePhone = { phoneVisible = !phoneVisible },
            onEdit = {
                navigator?.push("EditProfile") {
                    EditProfileScreen(onBack = { navigator.pop() })
                }
            },
            onQr = { showingQr = true },
            onBack = onBack,
        )
        CallBar()
        NotePlaybackPill(
            onOpen = { track -> navigator?.openNote(track) },
            margin = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp),
        )
        if (showingProxy) ProxySettingsSheet(onDismiss = { showingProxy = false })
        if (showingQr) {
            ProfileQrSheet(
                name = state.profile?.fullName.orEmpty(),
                avatarUrl = state.profile?.avatarUrl,
                loadLink = { account.profile.ownLink() },
                onDismiss = { showingQr = false },
            )
        }

        Column(Modifier.padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                SettingsNavTile(
                    icon = Symbols.badge,
                    label = stringResource(R.string.digital_id_title),
                    onTap = rememberDigitalIdOpener(WebAppEntryPoint.SETTINGS),
                )
                SettingsDivider()
                val sferumTitle = stringResource(R.string.settings_tab_sferum_title)
                SettingsNavTile(
                    icon = Symbols.language,
                    label = stringResource(R.string.settings_tab_sferum_sign_in),
                    isLast = true,
                    onTap = { navigator?.openEntryApp(EntryApp.Sferum, sferumTitle) },
                )
            }

            Spacer(Modifier.height(12.dp))
            CustomizationSection(onOpen = { category ->
                val target = navigator ?: return@CustomizationSection
                when (category) {
                    CustomizationCategory.Theme -> target.push("ThemeSettings") { ThemeSettingsScreen(onBack = { target.pop() }) }
                    CustomizationCategory.Appearance -> target.push("Appearance") { AppearanceScreen(onBack = { target.pop() }) }
                    CustomizationCategory.Wallpaper -> target.push("ChatBackground") { ChatBackgroundScreen(account.accountId, onBack = { target.pop() }) }
                    CustomizationCategory.Fonts -> target.push("FontSettings") { FontSettingsScreen(onBack = { target.pop() }) }
                    CustomizationCategory.AppIcon -> target.push("AppIcon") { AppIconScreen(onBack = { target.pop() }) }
                }
            })

            Spacer(Modifier.height(12.dp))
            SettingsCard {
                SettingsNavTile(
                    icon = Symbols.chat,
                    label = stringResource(R.string.chat_settings_title),
                    onTap = { navigator?.push("ChatSettings") { ChatSettingsScreen(onBack = { navigator.pop() }) } },
                )
                SettingsDivider()
                SettingsNavTile(
                    icon = Symbols.notifications_active,
                    label = stringResource(R.string.notifications_title),
                    onTap = { navigator?.push("Notifications") { NotificationSettingsScreen(onBack = { navigator.pop() }) } },
                )
                SettingsDivider()
                SettingsNavTile(
                    icon = Symbols.storage,
                    label = stringResource(R.string.storage_title),
                    onTap = { navigator?.push("Storage") { StorageScreen(onBack = { navigator.pop() }) } },
                )
                SettingsDivider()
                SettingsNavTile(
                    icon = Symbols.vpn_lock,
                    label = stringResource(R.string.proxy_settings_title),
                    onTap = { showingProxy = true },
                )
                SettingsDivider()
                NotPortedTile(Symbols.shield_lock, R.string.login_spoof_redacted, notPorted)
                SettingsDivider()
                SettingsNavTile(
                    icon = Symbols.lock,
                    label = stringResource(R.string.security_title),
                    onTap = { navigator?.push("Privacy") { PrivacyScreen(onBack = { navigator.pop() }) } },
                )
                SettingsDivider()
                SettingsNavTile(
                    icon = Symbols.history,
                    label = stringResource(R.string.story_archive),
                    onTap = { navigator?.push("StoryArchive") { StoryArchiveScreen(onBack = { navigator.pop() }) } },
                )
                SettingsDivider()
                SettingsNavTile(
                    icon = Symbols.devices,
                    label = stringResource(R.string.devices_title),
                    isLast = true,
                    onTap = { navigator?.push("Devices") { DevicesScreen(onBack = { navigator.pop() }) } },
                )
            }

            AnimatedVisibility(
                visible = debugVisible || FrameTracer.status == FrameTracer.Status.Recording,
                enter = expandVertically(tween(340)) + fadeIn(tween(340)),
                exit = shrinkVertically(tween(340)) + fadeOut(tween(340)),
            ) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    SettingsCard {
                        SettingsNavTile(
                            icon = Symbols.construction,
                            label = stringResource(R.string.settings_developer),
                            isLast = true,
                            onTap = { navigator?.push("Developer") { DevMenuScreen(onBack = { navigator.pop() }) } },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            val kometSettings = stringResource(R.string.settings_komet)
            SettingsCard {
                if (UpdateChecker.configured) {
                    UpdateCheckTile()
                    SettingsDivider()
                }
                SettingsNavTile(
                    label = "Komet",
                    leading = {
                        AsyncImage(
                            model = R.drawable.komet,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(cs.onSurfaceVariant),
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    onTap = { notPorted(kometSettings) },
                )
                SettingsDivider()
                SettingsNavTile(
                    icon = Symbols.logout,
                    label = stringResource(R.string.settings_sign_out),
                    tintColor = cs.error,
                    isLast = true,
                    onTap = { showLogoutSheet = true },
                )
            }

            Spacer(Modifier.height(28.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            secretTaps += 1
                            if (secretTaps >= 7) {
                                secretTaps = 0
                                debugVisible = !debugVisible
                            }
                        }
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    textAlign = TextAlign.Center,
                    color = cs.onSurfaceVariant.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.W400,
                )
            }
            Spacer(Modifier.height(bottomContentPadding + 12.dp))
        }
    }

    if (showLogoutSheet) {
        LogoutSheet(
            onConfirm = {
                showLogoutSheet = false
                onLogout()
            },
            onDismiss = { showLogoutSheet = false },
        )
    }
}

@Composable
private fun ProfileHeader(
    profile: UserProfile?,
    online: Boolean,
    phoneVisible: Boolean,
    onTogglePhone: () -> Unit,
    onEdit: () -> Unit,
    onQr: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val headerHeight = 268.dp
    val fullName = profile?.fullName.orEmpty()
    val phone = profile?.phone ?: stringResource(R.string.settings_phone_unavailable)

    Box(Modifier.fillMaxWidth().height(headerHeight)) {
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = 8.dp, start = 8.dp, end = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) HeaderIconButton(Symbols.arrow_back, size = 24.dp, onClick = onBack)
            HeaderIconButton(Symbols.qr_code_2, size = 26.dp, onClick = onQr)
            Spacer(Modifier.weight(1f))
            HeaderIconButton(Symbols.edit, size = 22.dp, onClick = onEdit)
        }

        LetterAvatar(
            name = fullName,
            avatarUrl = profile?.avatarUrl,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 68.dp),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = fullName,
                color = cs.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            )
            run {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SymbolIcon(
                        codepoint = Symbols.check_circle,
                        color = if (online) androidx.compose.ui.graphics.Color(OnlineGreen) else cs.outline,
                        size = 15.dp,
                        fill = true,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(if (online) R.string.presence_online else R.string.presence_offline),
                        color = cs.onSurfaceVariant,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.W400,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onTogglePhone,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PhoneSpoiler(text = phone, visible = phoneVisible)
                Spacer(Modifier.width(4.dp))
                SymbolIcon(
                    codepoint = if (phoneVisible) Symbols.visibility else Symbols.visibility_off,
                    color = cs.outline,
                    size = 14.dp,
                )
            }
        }
    }
}

@Composable
private fun HeaderIconButton(codepoint: Int, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(codepoint = codepoint, color = cs.onSurfaceVariant, size = size)
    }
}

@Composable
private fun LetterAvatar(name: String, avatarUrl: String? = null, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(88.dp)
            .clip(CircleShape)
            .avatarFill(name)
            .border(2.5.dp, cs.primary.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.firstOrNull()?.uppercase() ?: "?",
            color = AvatarFill.Letter,
            fontSize = 32.sp,
            fontWeight = FontWeight.W600,
        )
        if (!avatarUrl.isNullOrEmpty()) {
            AsyncImage(
                model = avatarUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun PhoneSpoiler(text: String, visible: Boolean) {
    val cs = MaterialTheme.colorScheme
    Text(
        text = text,
        color = cs.onSurfaceVariant,
        fontSize = 14.sp,
        fontWeight = FontWeight.W400,
        letterSpacing = 0.5.sp,
        modifier = Modifier.spoiler(revealed = visible, color = cs.onSurfaceVariant),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogoutSheet(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_sign_out_confirm_title),
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_sign_out_confirm_message),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(20.dp))
            FilledTonalButton(
                onClick = onConfirm,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = cs.error,
                    contentColor = cs.onError,
                ),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 14.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_sign_out),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.W600,
                )
            }
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.spoof_dialog_cancel), color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun NotPortedTile(
    icon: Int,
    label: Int,
    notPorted: (String) -> Unit,
    isLast: Boolean = false,
) {
    val text = stringResource(label)
    SettingsNavTile(icon = icon, label = text, isLast = isLast, onTap = { notPorted(text) })
}

/** The original's "Check for updates" row: shown only when the build knows where updates lie. */
@Composable
private fun UpdateCheckTile() {
    val context = LocalContext.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val upToDate = stringResource(R.string.update_up_to_date)
    val failed = stringResource(R.string.update_check_failed)
    var checking by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<AppUpdate?>(null) }
    SettingsNavTile(
        icon = Symbols.system_update,
        label = stringResource(if (checking) R.string.update_checking else R.string.update_check),
        onTap = {
            if (checking) return@SettingsNavTile
            checking = true
            scope.launch {
                val result = UpdateChecker.checkNow(context)
                checking = false
                when (result.status) {
                    UpdateCheckStatus.Available -> found = result.update
                    UpdateCheckStatus.UpToDate -> showNotification(upToDate)
                    UpdateCheckStatus.Failed -> showNotification(failed)
                }
            }
        },
    )
    found?.let { UpdateSheet(it) { found = null } }
}
