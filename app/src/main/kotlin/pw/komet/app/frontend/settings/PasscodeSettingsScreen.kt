package pw.komet.app.frontend.settings

import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.security.AppLock
import pw.komet.app.core.security.ArchiveLock
import pw.komet.app.core.security.Biometrics
import pw.komet.app.frontend.lock.LockGlyph
import pw.komet.app.frontend.lock.PasscodeSetupScreen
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

/**
 * Port of `passcode_settings_screen.dart`: the padlock card, then either "Enable" or change,
 * biometrics (only where the device has one enrolled), auto-lock and "Disable".
 */
@Composable
fun PasscodeSettingsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val scope = rememberCoroutineScope()
    val enabled by AppLock.enabled.collectAsStateWithLifecycle()
    val biometric by AppLock.biometric.collectAsStateWithLifecycle()
    val idleMinutes by AppLock.idleMinutes.collectAsStateWithLifecycle()
    val biometricAvailable = remember { Biometrics.available(context) }
    var pickingIdle by remember { mutableStateOf(false) }
    var confirmingDisable by remember { mutableStateOf(false) }
    val title = stringResource(R.string.passcode_title)
    val enabledText = stringResource(R.string.passcode_enabled)
    val changedText = stringResource(R.string.passcode_changed)
    val reason = stringResource(R.string.lock_biometric_reason)
    val cancel = stringResource(R.string.passcode_cancel)

    fun setUp(changing: Boolean) {
        navigator?.push("PasscodeSetup") {
            PasscodeSetupScreen(
                title = title,
                onSave = AppLock::setPin,
                onDone = {
                    navigator.pop()
                    showNotification(if (changing) changedText else enabledText)
                },
                onBack = { navigator.pop() },
            )
        }
    }

    fun idleLabel(minutes: Int) =
        if (minutes <= 0) context.getString(R.string.passcode_auto_lock_off) else context.getString(R.string.passcode_auto_lock_after, minutes)

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = title, onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        ) {
            LockHero(
                enabled = enabled,
                title = title,
                description = stringResource(if (enabled) R.string.passcode_on_description else R.string.passcode_off_description),
            )
            Spacer(Modifier.height(16.dp))
            if (!enabled) {
                EnableButton(stringResource(R.string.passcode_enable)) { setUp(changing = false) }
            } else {
                SettingsCard {
                    SettingsNavTile(
                        icon = Symbols.password,
                        label = stringResource(R.string.passcode_change),
                        onTap = {
                            scope.launch {
                                AppLock.confirm()
                                setUp(changing = true)
                            }
                        },
                    )
                    if (biometricAvailable) {
                        SettingsDivider()
                        SettingsToggleTile(
                            icon = Symbols.fingerprint,
                            label = stringResource(R.string.passcode_biometric),
                            subtitle = stringResource(R.string.passcode_biometric_hint),
                            value = biometric,
                            onChanged = { on ->
                                scope.launch {
                                    if (on && !Biometrics.authenticate(context, reason, cancel)) return@launch
                                    AppLock.setBiometric(on)
                                }
                            },
                        )
                    }
                    SettingsDivider()
                    SettingsNavTile(
                        icon = Symbols.timer,
                        label = stringResource(R.string.passcode_auto_lock),
                        isLast = true,
                        trailing = { Text(idleLabel(idleMinutes), color = cs.primary, fontSize = 14.5.sp) },
                        onTap = { pickingIdle = true },
                    )
                }
                Spacer(Modifier.height(12.dp))
                SettingsCard {
                    SettingsNavTile(
                        icon = Symbols.lock_open,
                        label = stringResource(R.string.passcode_disable),
                        tintColor = cs.error,
                        isLast = true,
                        onTap = {
                            scope.launch {
                                AppLock.confirm()
                                confirmingDisable = true
                            }
                        },
                    )
                }
            }
            Text(
                stringResource(R.string.passcode_forgot_hint),
                color = cs.onSurfaceVariant,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 14.dp),
            )
        }
    }

    if (pickingIdle) {
        OptionSheet(
            OptionPick(
                title = stringResource(R.string.passcode_auto_lock),
                current = idleMinutes.toString(),
                options = AppLock.IDLE_OPTIONS.map { it.toString() to idleLabel(it) },
                hint = stringResource(R.string.passcode_auto_lock_hint),
            ) { AppLock.setIdleMinutes(it.toInt()) },
        ) { pickingIdle = false }
    }
    if (confirmingDisable) {
        val disabledText = stringResource(R.string.passcode_disabled)
        ConfirmCard(
            title = stringResource(R.string.passcode_disable_title),
            message = stringResource(R.string.passcode_disable_message),
            confirmLabel = stringResource(R.string.passcode_disable_action),
            cancelLabel = cancel,
            destructive = true,
            onConfirm = {
                confirmingDisable = false
                AppLock.disable()
                showNotification(disabledText)
            },
            onDismiss = { confirmingDisable = false },
        )
    }
}

/** The original's `LockHero`: the padlock in a disc that fills with the accent once the lock is on. */
@Composable
private fun LockHero(enabled: Boolean, title: String, description: String) {
    val cs = MaterialTheme.colorScheme
    val closed by animateFloatAsState(if (enabled) 1f else 0f, tween(460, easing = EaseOutBack), label = "heroLock")
    val tone = closed.coerceIn(0f, 1f)
    val disc = lerp(cs.surfaceContainerHighest, cs.primaryContainer, tone)
    SettingsCard {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(96.dp).background(disc, CircleShape), contentAlignment = Alignment.Center) {
                LockGlyph(closed, lerp(cs.onSurfaceVariant, cs.onPrimaryContainer, tone), disc, Modifier.size(52.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(title, color = cs.onSurface, fontSize = 20.sp, fontWeight = FontWeight.W600, fontFamily = UnboundedFontFamily)
            Spacer(Modifier.height(8.dp))
            Text(description, color = cs.onSurfaceVariant, fontSize = 14.sp, lineHeight = 19.6.sp, textAlign = TextAlign.Center)
        }
    }
}

/**
 * Port of `archive_lock_settings_screen.dart`. Deviation: reached from Settings → Security,
 * since the chat settings screen that holds it in the original is not ported; it is gated by
 * the archive's own code, as there.
 */
@Composable
fun ArchiveLockSettingsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val navigator = LocalScreenNavigator.current
    val showNotification = LocalShowNotification.current
    val lock = AppLock.archive
    val enabled by lock.enabled.collectAsStateWithLifecycle()
    val relockMinutes by lock.relockMinutes.collectAsStateWithLifecycle()
    var pickingRelock by remember { mutableStateOf(false) }
    var confirmingDisable by remember { mutableStateOf(false) }
    val title = stringResource(R.string.archive_lock_title)
    val enabledText = stringResource(R.string.archive_lock_enabled)
    val changedText = stringResource(R.string.archive_lock_changed)
    DisposableEffect(Unit) {
        lock.retain()
        onDispose { lock.release() }
    }

    fun setUp(changing: Boolean) {
        navigator?.push("PasscodeSetup") {
            PasscodeSetupScreen(
                title = title,
                onSave = lock::setPin,
                onDone = {
                    navigator.pop()
                    showNotification(if (changing) changedText else enabledText)
                },
                onBack = { navigator.pop() },
            )
        }
    }

    fun relockLabel(minutes: Int) = when {
        minutes <= 0 -> context.getString(R.string.archive_lock_relock_now)
        minutes % 60 == 0 -> context.getString(R.string.archive_lock_relock_hours, minutes / 60)
        else -> context.getString(R.string.passcode_auto_lock_after, minutes)
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = title, onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        ) {
            LockHero(
                enabled = enabled,
                title = title,
                description = stringResource(if (enabled) R.string.archive_lock_on_description else R.string.archive_lock_off_description),
            )
            Spacer(Modifier.height(16.dp))
            if (!enabled) {
                EnableButton(stringResource(R.string.archive_lock_enable)) { setUp(changing = false) }
            } else {
                SettingsCard {
                    SettingsNavTile(icon = Symbols.password, label = stringResource(R.string.archive_lock_change), onTap = { setUp(changing = true) })
                    SettingsDivider()
                    SettingsNavTile(
                        icon = Symbols.timer,
                        label = stringResource(R.string.archive_lock_relock),
                        isLast = true,
                        trailing = { Text(relockLabel(relockMinutes), color = cs.primary, fontSize = 14.5.sp) },
                        onTap = { pickingRelock = true },
                    )
                }
                Spacer(Modifier.height(12.dp))
                SettingsCard {
                    SettingsNavTile(
                        icon = Symbols.lock_open,
                        label = stringResource(R.string.archive_lock_disable),
                        tintColor = cs.error,
                        isLast = true,
                        onTap = { confirmingDisable = true },
                    )
                }
            }
            Text(
                stringResource(R.string.archive_lock_forgot_hint),
                color = cs.onSurfaceVariant,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 14.dp),
            )
        }
    }

    if (pickingRelock) {
        OptionSheet(
            OptionPick(
                title = stringResource(R.string.archive_lock_relock),
                current = relockMinutes.toString(),
                options = ArchiveLock.RELOCK_OPTIONS.map { it.toString() to relockLabel(it) },
                hint = stringResource(R.string.archive_lock_relock_hint),
            ) { lock.setRelockMinutes(it.toInt()) },
        ) { pickingRelock = false }
    }
    if (confirmingDisable) {
        val disabledText = stringResource(R.string.archive_lock_disabled)
        ConfirmCard(
            title = stringResource(R.string.archive_lock_disable_title),
            message = stringResource(R.string.archive_lock_disable_message),
            confirmLabel = stringResource(R.string.archive_lock_disable_action),
            cancelLabel = stringResource(R.string.passcode_cancel),
            destructive = true,
            onConfirm = {
                confirmingDisable = false
                lock.disable()
                showNotification(disabledText)
            },
            onDismiss = { confirmingDisable = false },
        )
    }
}

@Composable
private fun EnableButton(label: String, onTap: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(cs.primary)
            .clickable(onClick = onTap),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(Symbols.lock, color = cs.onPrimary, size = 20.dp)
        Spacer(Modifier.width(8.dp))
        Text(label, color = cs.onPrimary, fontSize = 15.sp, fontWeight = FontWeight.W600)
    }
}
