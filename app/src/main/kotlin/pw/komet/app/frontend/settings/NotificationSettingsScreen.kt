package pw.komet.app.frontend.settings

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import pw.komet.app.core.config.ChatPreferences
import pw.komet.app.core.push.LauncherBadge
import pw.komet.app.data.profile.PrivacySettings
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.widgets.StopScrollWhenHidden
import pw.komet.app.frontend.widgets.TraceScroll
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.R
import pw.komet.app.core.push.BackgroundConnection
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalScreenHidden
import kotlinx.coroutines.flow.collectLatest
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * Port of `notifications_screen.dart`: the background connection (its FKM switch) and the
 * battery exemption; every notification and the message text in them; dialogs on or off,
 * groups on, replies only or off, and "Other notifications" (calls, new contacts); the
 * system channel settings; the launcher badge (only where the launcher takes a number, see
 * [LauncherBadge]); and haptics. The push settings are the account's, kept locally first
 * ([pw.komet.app.data.profile.PrivacyRepository.updateLocally]); the rest are the device's.
 */
@Composable
fun NotificationSettingsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val view = LocalView.current
    val navigator = LocalScreenNavigator.current
    val privacy = LocalAccountSession.current.privacy
    val push by privacy.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val enabled by remember(context) { BackgroundConnection.enabled(context) }.collectAsStateWithLifecycle()
    var allEnabled by ChatPreferences.state(ChatPreferences.Flag.NOTIFICATIONS)
    var haptics by ChatPreferences.state(ChatPreferences.Flag.HAPTICS)
    var picking by remember { mutableStateOf<OptionPick?>(null) }
    val badgeSupported = remember { LauncherBadge.supported(context) }
    val modeOn = stringResource(R.string.notifications_mode_on)
    val modeOff = stringResource(R.string.notifications_mode_off)
    val modeReplies = stringResource(R.string.notifications_mode_replies)
    fun modeLabel(mode: String) = when (mode) {
        PrivacySettings.PUSH_OFF -> modeOff
        PrivacySettings.PUSH_REPLIES -> modeReplies
        else -> modeOn
    }
    fun save(key: String, value: JsonElement) {
        scope.launch { privacy.updateLocally(mapOf(key to value)) }
    }
    var batteryRestricted by remember(context) { mutableStateOf<Boolean?>(null) }
    val permissionDenied = stringResource(R.string.notifications_fkm_permission_denied)

    val hidden = LocalScreenHidden.current
    LifecycleResumeEffect(context, hidden) {
        val refresh = scope.launch {
            snapshotFlow { hidden.value }.collectLatest { covered ->
                if (!covered) batteryRestricted = isBatteryRestricted(context)
            }
        }
        onPauseOrDispose { refresh.cancel() }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) BackgroundConnection.setEnabled(context, true) else showNotification(permissionDenied)
    }

    fun toggle(value: Boolean) {
        if (value && !hasNotificationPermission(context)) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        BackgroundConnection.setEnabled(context, value)
    }

    Column(Modifier.fillMaxSize().background(cs.surface).safeDrawingPadding()) {
        KometTopBar(title = stringResource(R.string.notifications_title), onBack = onBack)
        val scroll = rememberLazyListState()
        StopScrollWhenHidden(scroll)
        TraceScroll("Notifications", scroll)
        LazyColumn(
            state = scroll,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "network") {
                Column {
                    SectionTitle(stringResource(R.string.notifications_network_section_title))
                    SettingsCard {
                        SettingsToggleTile(
                            icon = Symbols.cell_tower,
                            label = stringResource(R.string.notifications_background_label),
                            subtitle = stringResource(R.string.notifications_background_subtitle),
                            value = enabled == true,
                            onChanged = ::toggle,
                        )
                        SettingsDivider()
                        SettingsNavTile(
                            icon = Symbols.battery_saver,
                            label = stringResource(R.string.notifications_battery_label),
                            subtitle = stringResource(R.string.notifications_battery_subtitle),
                            trailing = if (batteryRestricted == true) {
                                { SymbolIcon(codepoint = Symbols.error, color = cs.error, size = 22.dp, fill = true) }
                            } else {
                                null
                            },
                            isLast = true,
                            onTap = {
                                scope.launch {
                                    openBatterySettings(context, batteryRestricted ?: isBatteryRestricted(context))
                                }
                            },
                        )
                    }
                }
            }
            item(key = "notifications") {
                SettingsCard {
                    SettingsToggleTile(
                        icon = Symbols.notifications,
                        label = stringResource(R.string.notifications_all_label),
                        value = allEnabled,
                        onChanged = { ChatPreferences.set(ChatPreferences.Flag.NOTIFICATIONS, it) },
                    )
                    SettingsDivider()
                    SettingsToggleTile(
                        icon = Symbols.chat,
                        label = stringResource(R.string.notifications_preview_label),
                        value = push.pushDetails,
                        enabled = allEnabled,
                        onChanged = { save(PrivacySettings.PUSH_DETAILS, JsonPrimitive(it)) },
                    )
                }
            }
            item(key = "modes") {
                val dimmed by animateFloatAsState(if (allEnabled) 1f else 0.4f, tween(200), label = "pushModes")
                Box(Modifier.graphicsLayer { alpha = dimmed }) {
                    SettingsCard {
                        val dialogs = stringResource(R.string.notifications_dialogs_label)
                        ValueRow(Symbols.person, dialogs, modeLabel(push.dialogsPush), locked = false) {
                            picking = OptionPick(
                                dialogs,
                                push.dialogsPush,
                                listOf(PrivacySettings.PUSH_ON to modeOn, PrivacySettings.PUSH_OFF to modeOff),
                            ) { save(PrivacySettings.DIALOGS_PUSH, JsonPrimitive(it)) }
                        }
                        SettingsDivider()
                        val groups = stringResource(R.string.notifications_groups_label)
                        ValueRow(Symbols.group, groups, modeLabel(push.chatsPush), locked = false) {
                            picking = OptionPick(
                                groups,
                                push.chatsPush,
                                listOf(
                                    PrivacySettings.PUSH_ON to modeOn,
                                    PrivacySettings.PUSH_REPLIES to modeReplies,
                                    PrivacySettings.PUSH_OFF to modeOff,
                                ),
                            ) { save(PrivacySettings.CHATS_PUSH, JsonPrimitive(it)) }
                        }
                        SettingsDivider()
                        SettingsNavTile(
                            icon = Symbols.notifications_unread,
                            label = stringResource(R.string.notifications_other_label),
                            isLast = true,
                            onTap = { navigator?.push("OtherNotifications") { OtherNotificationsScreen(onBack = { navigator.pop() }) } },
                        )
                    }
                    if (!allEnabled) Box(Modifier.matchParentSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } })
                }
            }
            item(key = "system") {
                SettingsCard {
                    SettingsNavTile(
                        icon = Symbols.tune,
                        label = stringResource(R.string.notifications_system_label),
                        subtitle = stringResource(R.string.notifications_system_subtitle),
                        isLast = true,
                        onTap = { openSystemSettings(context) },
                    )
                }
            }
            if (badgeSupported) {
                item(key = "badge") {
                    Column {
                        val badge by ChatPreferences.state(ChatPreferences.Flag.BADGE)
                        val badgeMuted by ChatPreferences.state(ChatPreferences.Flag.BADGE_INCLUDE_MUTED)
                        val badgeMessages by ChatPreferences.state(ChatPreferences.Flag.BADGE_COUNT_MESSAGES)
                        SectionTitle(stringResource(R.string.notifications_badge_section_title))
                        SettingsCard {
                            SettingsToggleTile(
                                icon = Symbols.app_badging,
                                label = stringResource(R.string.notifications_badge_label),
                                value = badge,
                                onChanged = { ChatPreferences.set(ChatPreferences.Flag.BADGE, it) },
                            )
                            SettingsDivider()
                            SettingsToggleTile(
                                icon = Symbols.notifications_off,
                                label = stringResource(R.string.notifications_badge_muted_label),
                                value = badgeMuted,
                                enabled = badge,
                                onChanged = { ChatPreferences.set(ChatPreferences.Flag.BADGE_INCLUDE_MUTED, it) },
                            )
                            SettingsDivider()
                            SettingsToggleTile(
                                icon = Symbols.mark_chat_unread,
                                label = stringResource(R.string.notifications_badge_messages_label),
                                subtitle = stringResource(R.string.notifications_badge_messages_subtitle),
                                value = badgeMessages,
                                enabled = badge,
                                onChanged = { ChatPreferences.set(ChatPreferences.Flag.BADGE_COUNT_MESSAGES, it) },
                            )
                        }
                    }
                }
            }
            item(key = "haptics") {
                Column {
                    SectionTitle(stringResource(R.string.notifications_haptics_section_title))
                    SettingsCard {
                        SettingsToggleTile(
                            icon = Symbols.vibration,
                            label = stringResource(R.string.notifications_haptics_label),
                            subtitle = stringResource(R.string.notifications_haptics_subtitle),
                            value = haptics,
                            onChanged = {
                                ChatPreferences.set(ChatPreferences.Flag.HAPTICS, it)
                                if (it) Haptics.send(view)
                            },
                        )
                    }
                }
            }
        }
    }
    picking?.let { OptionSheet(it, onDismiss = { picking = null }) }
}

/** The original's `_OtherNotificationsScreen`: calls and new contacts, both the account's. */
@Composable
private fun OtherNotificationsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val privacy = LocalAccountSession.current.privacy
    val push by privacy.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.notifications_other_label), onBack = onBack)
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            SettingsCard {
                SettingsToggleTile(
                    icon = Symbols.call,
                    label = stringResource(R.string.notifications_calls_label),
                    value = push.callPush,
                    onChanged = { on ->
                        val mode = if (on) PrivacySettings.PUSH_ON else PrivacySettings.PUSH_OFF
                        scope.launch { privacy.updateLocally(mapOf(PrivacySettings.CALL_PUSH to JsonPrimitive(mode))) }
                    },
                )
                SettingsDivider()
                SettingsToggleTile(
                    icon = Symbols.person_add,
                    label = stringResource(R.string.notifications_new_contacts_label),
                    value = push.pushNewContacts,
                    onChanged = { on ->
                        scope.launch { privacy.updateLocally(mapOf(PrivacySettings.PUSH_NEW_CONTACTS to JsonPrimitive(on))) }
                    },
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
        fontSize = 13.sp,
        fontWeight = FontWeight.W600,
        letterSpacing = 0.8.sp,
    )
}

private fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

private suspend fun isBatteryRestricted(context: Context): Boolean = withContext(Dispatchers.IO) {
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == false
}

@SuppressLint("BatteryLife")
private fun openBatterySettings(context: Context, restricted: Boolean) {
    val intent = if (restricted) {
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
    } else {
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }
    runCatching { context.startActivity(intent) }
}

private fun openSystemSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(intent) }
}
