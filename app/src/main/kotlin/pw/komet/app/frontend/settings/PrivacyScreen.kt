package pw.komet.app.frontend.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import pw.komet.app.R
import pw.komet.app.backend.Api
import pw.komet.app.backend.asApiError
import pw.komet.app.backend.text
import pw.komet.app.core.security.AppLock
import pw.komet.app.ui.format.formatDateNumeric
import kotlin.coroutines.cancellation.CancellationException
import pw.komet.app.data.profile.PrivacySettings
import pw.komet.app.frontend.LocalAccountSession
import pw.komet.app.frontend.chats.create.PillButton
import pw.komet.app.frontend.widgets.ConfirmCard
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

internal class OptionPick(
    val title: String,
    val current: String,
    val options: List<Pair<String, String>>,
    val hint: String? = null,
    val onPick: (String) -> Unit,
)

/**
 * Port of the privacy part of `security_screen.dart`: the blacklist, safe mode, who may call,
 * invite and find the account, what content it sees, who sees its online status and number,
 * the confidentiality switches, the blacklist and deleting the profile, with the cloud password
 * and the passcode on top. While safe mode is on, the four settings it fixes are locked, as in
 * the original; each confidentiality switch asks first, with the original's warning that the
 * server may refuse it. Family protection is hidden in the original and is not ported.
 */
@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val account = LocalAccountSession.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val settings by account.privacy.settings.collectAsStateWithLifecycle()
    var saving by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<OptionPick?>(null) }
    var confirmingSafeMode by remember { mutableStateOf(false) }
    var confirmingHidden by remember { mutableStateOf(false) }
    var confidential by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val deletionAt by account.profile.deletionAt.collectAsStateWithLifecycle()
    var confirmingDeletion by remember(deletionAt) { mutableStateOf(false) }
    var deletionBusy by remember { mutableStateOf(false) }
    var twoFactorOn by remember { mutableStateOf(account.twoFactor.known) }
    val passcodeOn by AppLock.enabled.collectAsStateWithLifecycle()
    LaunchedEffect(account.profile) {
        Api.authorized.first { it }
        account.profile.refreshDeletion()
    }
    LaunchedEffect(Unit) { twoFactorOn = account.twoFactor.enabled() }
    val deletionRequested = stringResource(R.string.security_delete_profile_requested)
    val deletionCanceled = stringResource(R.string.security_delete_profile_canceled)

    fun setDeletion(delete: Boolean) {
        if (deletionBusy) return
        deletionBusy = true
        scope.launch {
            runCatching { account.profile.setDeletion(delete) }
                .onSuccess { showNotification(if (delete) deletionRequested else deletionCanceled) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    showNotification(context.getString(R.string.security_delete_profile_error, error.asApiError().text(context)))
                }
            deletionBusy = false
        }
    }
    val locked = stringResource(R.string.security_mode_locked)
    val all = stringResource(R.string.security_privacy_all)
    val contacts = stringResource(R.string.security_privacy_contacts)
    val nobody = stringResource(R.string.security_privacy_nobody)
    val contentSafe = stringResource(R.string.security_content_safe)
    val contentAll = stringResource(R.string.security_content_all)
    fun label(value: String) = when (value) {
        PrivacySettings.ALL -> all
        PrivacySettings.NOBODY -> nobody
        else -> contacts
    }

    fun save(changes: Map<String, JsonElement>) {
        if (saving) return
        saving = true
        scope.launch {
            account.privacy.update(changes)?.let { error ->
                showNotification(context.getString(R.string.security_save_error, error.text(context)))
            }
            saving = false
        }
    }

    fun choose(key: String, title: String, current: String, options: List<Pair<String, String>>) {
        picking = OptionPick(title, current, options) { save(mapOf(key to JsonPrimitive(it))) }
    }

    fun lockedRow(action: () -> Unit) {
        if (settings.safeMode) showNotification(locked) else action()
    }

    val whoCanCall = stringResource(R.string.security_who_can_call)
    val whoCanInvite = stringResource(R.string.security_who_can_invite)
    val findByPhone = stringResource(R.string.security_find_by_phone)
    val showContent = stringResource(R.string.security_show_content)
    val onlineStatus = stringResource(R.string.security_show_online_status)
    val myNumber = stringResource(R.string.security_show_my_number)

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.security_title), onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        ) {
            SettingsCard {
                SettingsNavTile(
                    icon = Symbols.key,
                    label = stringResource(R.string.security_password_title),
                    subtitle = when (twoFactorOn) {
                        true -> stringResource(R.string.security_enabled_masc)
                        false -> stringResource(R.string.security_disabled_masc)
                        null -> null
                    },
                    trailing = if (twoFactorOn == false) {
                        { WarningBadge() }
                    } else {
                        null
                    },
                    onTap = {
                        navigator?.push("CloudPassword") {
                            CloudPasswordScreen(onBack = {
                                navigator.pop()
                                scope.launch { twoFactorOn = account.twoFactor.enabled() }
                            })
                        }
                    },
                )
                SettingsDivider()
                SettingsNavTile(
                    icon = Symbols.lock,
                    label = stringResource(R.string.passcode_title),
                    subtitle = stringResource(if (passcodeOn) R.string.security_enabled_masc else R.string.security_disabled_masc),
                    isLast = true,
                    onTap = { navigator?.push("PasscodeSettings") { PasscodeSettingsScreen(onBack = { navigator.pop() }) } },
                )
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                SettingsToggleTile(
                    icon = Symbols.lock,
                    label = stringResource(R.string.security_mode_title),
                    subtitle = stringResource(R.string.security_mode_subtitle),
                    value = settings.safeMode,
                    enabled = !saving,
                    onChanged = { on -> if (on) confirmingSafeMode = true else save(PrivacySettings.safeModeChanges(false)) },
                )
                SettingsDivider()
                ValueRow(Symbols.call, whoCanCall, label(settings.incomingCall), settings.safeMode) {
                    lockedRow { choose("INCOMING_CALL", whoCanCall, settings.incomingCall, listOf("ALL" to all, "CONTACTS" to contacts)) }
                }
                SettingsDivider()
                ValueRow(Symbols.group, whoCanInvite, label(settings.chatsInvite), settings.safeMode) {
                    lockedRow { choose("CHATS_INVITE", whoCanInvite, settings.chatsInvite, listOf("ALL" to all, "CONTACTS" to contacts)) }
                }
                SettingsDivider()
                ValueRow(Symbols.contact_phone, findByPhone, label(settings.searchByPhone), settings.safeMode) {
                    lockedRow { choose("SEARCH_BY_PHONE", findByPhone, settings.searchByPhone, listOf("ALL" to all, "CONTACTS" to contacts)) }
                }
                SettingsDivider()
                ValueRow(Symbols.filter_alt, showContent, if (settings.contentLevelAccess) contentSafe else contentAll, settings.safeMode) {
                    lockedRow {
                        picking = OptionPick(
                            showContent,
                            if (settings.contentLevelAccess) SAFE else ALL_CONTENT,
                            listOf(SAFE to contentSafe, ALL_CONTENT to contentAll),
                        ) { save(mapOf("CONTENT_LEVEL_ACCESS" to JsonPrimitive(it == SAFE))) }
                    }
                }
                SettingsDivider()
                ValueRow(Symbols.visibility_off, onlineStatus, if (settings.hidden) nobody else contacts, false) {
                    picking = OptionPick(
                        onlineStatus,
                        if (settings.hidden) HIDDEN else "CONTACTS",
                        listOf("CONTACTS" to contacts, HIDDEN to nobody),
                    ) { value -> if (value == HIDDEN) confirmingHidden = true else save(mapOf("HIDDEN" to JsonPrimitive(false))) }
                }
                SettingsDivider()
                ValueRow(Symbols.contact_page, myNumber, label(settings.phoneNumberPrivacy), false, isLast = true) {
                    choose("PHONE_NUMBER_PRIVACY", myNumber, settings.phoneNumberPrivacy, listOf("ALL" to all, "CONTACTS" to contacts, "NOBODY" to nobody))
                }
            }
            Text(
                text = stringResource(R.string.security_confidentiality_header),
                color = cs.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.W600,
                letterSpacing = 0.6.sp,
                modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
            )
            SettingsCard {
                listOf(
                    Triple(Symbols.description, R.string.security_read_receipts, "SHOW_READ_MARK" to settings.showReadMark),
                    Triple(Symbols.keyboard_alt, R.string.security_alt_keyboard, "ALT_KEYBOARD" to settings.altKeyboard),
                    Triple(Symbols.warning, R.string.security_unsafe_files, "UNSAFE_FILES" to settings.unsafeFiles),
                    Triple(Symbols.mic, R.string.security_audio_transcription, "AUDIO_TRANSCRIPTION_ENABLED" to settings.audioTranscription),
                ).forEachIndexed { index, (icon, label, setting) ->
                    if (index > 0) SettingsDivider()
                    SettingsToggleTile(
                        icon = icon,
                        label = stringResource(label),
                        value = setting.second,
                        enabled = !saving,
                        onChanged = { confidential = setting.first to it },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                SettingsNavTile(
                    icon = Symbols.block,
                    label = stringResource(R.string.security_blacklist_title),
                    isLast = true,
                    onTap = { navigator?.push("Blacklist") { BlacklistScreen(onBack = { navigator.pop() }) } },
                )
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                val at = deletionAt
                SettingsNavTile(
                    icon = if (at != null) Symbols.error else Symbols.person_remove,
                    label = if (at != null) {
                        stringResource(R.string.security_delete_profile_scheduled, formatDateNumeric(at))
                    } else {
                        stringResource(R.string.security_delete_profile_title)
                    },
                    subtitle = if (at == null) stringResource(R.string.security_delete_profile_subtitle) else null,
                    tintColor = cs.error,
                    isLast = at == null,
                    showChevron = false,
                    onTap = if (at == null && !deletionBusy) {
                        { confirmingDeletion = true }
                    } else {
                        null
                    },
                )
                if (at != null) {
                    SettingsDivider()
                    SettingsNavTile(
                        icon = Symbols.undo,
                        label = stringResource(R.string.security_delete_profile_keep),
                        isLast = true,
                        showChevron = false,
                        onTap = if (!deletionBusy) {
                            { setDeletion(false) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    picking?.let { pick -> OptionSheet(pick) { picking = null } }
    if (confirmingSafeMode) SafeModeSheet(onDismiss = { confirmingSafeMode = false }) {
        confirmingSafeMode = false
        save(PrivacySettings.safeModeChanges(true))
    }
    confidential?.let { (key, value) ->
        ConfirmCard(
            title = stringResource(R.string.security_confirm_title),
            message = stringResource(R.string.security_confidentiality_warning),
            confirmLabel = stringResource(R.string.spoof_dialog_yes),
            cancelLabel = stringResource(R.string.security_confidentiality_decline),
            destructive = false,
            onConfirm = {
                confidential = null
                save(mapOf(key to JsonPrimitive(value)))
            },
            onDismiss = { confidential = null },
        )
    }
    if (confirmingDeletion) {
        ConfirmCard(
            title = stringResource(R.string.security_delete_profile_confirm_title),
            message = stringResource(R.string.security_delete_profile_confirm_message),
            confirmLabel = stringResource(R.string.security_delete_profile_confirm_action),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = true,
            onConfirm = {
                confirmingDeletion = false
                setDeletion(true)
            },
            onDismiss = { confirmingDeletion = false },
        )
    }
    if (confirmingHidden) {
        ConfirmCard(
            title = stringResource(R.string.security_confirm_title),
            message = stringResource(R.string.security_hidden_status_warning),
            confirmLabel = stringResource(R.string.spoof_dialog_yes),
            cancelLabel = stringResource(R.string.chat_info_action_cancel),
            destructive = false,
            onConfirm = {
                confirmingHidden = false
                save(mapOf("HIDDEN" to JsonPrimitive(true)))
            },
            onDismiss = { confirmingHidden = false },
        )
    }
}

private const val SAFE = "SAFE"
private const val ALL_CONTENT = "ALL"
private const val HIDDEN = "NONE"

@Composable
private fun WarningBadge() {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(22.dp).background(cs.error, CircleShape), contentAlignment = Alignment.Center) {
        SymbolIcon(Symbols.priority_high, color = cs.onError, size = 14.dp)
    }
}

@Composable
internal fun ValueRow(icon: Int, label: String, value: String, locked: Boolean, isLast: Boolean = false, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    SettingsNavTile(
        icon = icon,
        label = label,
        isLast = isLast,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (locked) {
                    SymbolIcon(Symbols.lock, color = cs.outline, size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(value, color = cs.onSurfaceVariant, fontSize = 14.sp)
            }
        },
        onTap = onTap,
    )
}

/** The original's `_showOptionSheet`: the choices, the current one ticked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OptionSheet(pick: OptionPick, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(
                text = pick.title,
                color = cs.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.W600,
                fontFamily = UnboundedFontFamily,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            )
            pick.hint?.let {
                Text(it, color = cs.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp))
            }
            pick.options.forEach { (value, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onDismiss()
                            if (value != pick.current) pick.onPick(value)
                        }
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, color = cs.onSurface, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    if (value == pick.current) SymbolIcon(Symbols.check, color = cs.primary, size = 22.dp)
                }
            }
        }
    }
}

/** The original's safe-mode card: what turning it on changes, and the button that does it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SafeModeSheet(onDismiss: () -> Unit, onEnable: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(64.dp).background(cs.primary.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                SymbolIcon(Symbols.encrypted, color = cs.primary, size = 32.dp)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.security_mode_title),
                color = cs.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
                fontFamily = UnboundedFontFamily,
            )
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.security_mode_sheet_subtitle), color = cs.onSurfaceVariant, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            listOf(
                Symbols.contact_phone to R.string.security_mode_sheet_search,
                Symbols.call to R.string.security_mode_sheet_calls,
                Symbols.group to R.string.security_mode_sheet_invites,
                Symbols.filter_alt to R.string.security_mode_sheet_content,
            ).forEach { (icon, text) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SymbolIcon(icon, color = cs.primary, size = 22.dp)
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(text), color = cs.onSurface, fontSize = 15.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            PillButton(
                label = stringResource(R.string.security_mode_sheet_enable),
                filled = true,
                enabled = true,
                onTap = onEnable,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
