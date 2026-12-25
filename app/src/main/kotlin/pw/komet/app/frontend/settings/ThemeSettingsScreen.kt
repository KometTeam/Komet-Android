package pw.komet.app.frontend.settings

import pw.komet.app.frontend.widgets.Haptics
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import pw.komet.app.frontend.widgets.TraceScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.view.HapticFeedbackConstants
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.config.AppThemeMode
import pw.komet.app.core.config.DayTime
import pw.komet.app.core.config.ThemeConfig
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.LocalThemeReveal

private data class ModeItem(val mode: AppThemeMode, val icon: Int, val label: Int)

private val ModeItems = listOf(
    ModeItem(AppThemeMode.System, Symbols.brightness_auto, R.string.theme_settings_mode_system),
    ModeItem(AppThemeMode.Light, Symbols.light_mode, R.string.theme_settings_mode_light),
    ModeItem(AppThemeMode.Dark, Symbols.dark_mode, R.string.theme_settings_mode_dark),
    ModeItem(AppThemeMode.Schedule, Symbols.schedule, R.string.theme_settings_mode_schedule),
)

@Composable
fun ThemeSettingsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    TraceScroll("ThemeSettings", scroll)
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.theme_settings_title), onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        ) {
            ThemeModeCard()
            Spacer(Modifier.height(12.dp))
            AmoledCard()
            Spacer(Modifier.height(12.dp))
            ScheduleCard()
        }
    }
}

@Composable
private fun ThemeCard(
    padding: androidx.compose.foundation.layout.PaddingValues,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(cs.surfaceContainerHigh)
            .padding(padding),
    ) {
        Column(content = content)
    }
}

@Composable
private fun ThemeModeCard() {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val reveal = LocalThemeReveal.current
    val current = ThemeConfig.mode

    ThemeCard(padding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 12.dp)) {
        Text(stringResource(R.string.theme_settings_mode_card_title), color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W700)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.theme_settings_mode_card_subtitle),
            color = cs.onSurfaceVariant,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        ModeItems.forEach { item ->
            RadioTile(
                icon = item.icon,
                label = stringResource(item.label),
                selected = current == item.mode,
                onTapAt = { pos ->
                    if (current == item.mode) return@RadioTile
                    Haptics.perform(view, HapticFeedbackConstants.CLOCK_TICK)
                    val apply = {
                        ThemeConfig.applyMode(item.mode)
                        scope.launch { ThemeConfig.persist(context) }
                        Unit
                    }
                    if (reveal != null) reveal.trigger(pos, apply) else apply()
                },
            )
        }
    }
}

@Composable
private fun AmoledCard() {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val reveal = LocalThemeReveal.current
    val value = ThemeConfig.amoled

    var rootOffset by remember { mutableStateOf(Offset.Zero) }
    var lastPointer by remember { mutableStateOf(Offset.Zero) }

    Box(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { rootOffset = it.boundsInRoot().topLeft }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.firstOrNull()?.let { lastPointer = it.position }
                    }
                }
            },
    ) {
        ThemeCard(padding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, top = 14.dp, end = 12.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SymbolIcon(Symbols.contrast, color = cs.onSurface, size = 24.dp, weight = 500)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.theme_settings_amoled_title), color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W700)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.theme_settings_amoled_subtitle),
                        color = cs.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                }
                Switch(
                    checked = value,
                    onCheckedChange = { v ->
                        Haptics.perform(view, HapticFeedbackConstants.CLOCK_TICK)
                        val apply = {
                            ThemeConfig.applyAmoled(v)
                            scope.launch { ThemeConfig.persist(context) }
                            Unit
                        }
                        val pos = rootOffset + lastPointer
                        if (reveal != null) reveal.trigger(pos, apply) else apply()
                    },
                )
            }
        }
    }
}

@Composable
private fun ScheduleCard() {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mode = ThemeConfig.mode
    val schedule = ThemeConfig.schedule
    val enabled = mode == AppThemeMode.Schedule
    val opacity by animateFloatAsState(if (enabled) 1f else 0.5f, tween(200), label = "scheduleOpacity")

    var editing by remember { mutableStateOf<Boolean?>(null) }

    Box(Modifier.alpha(opacity)) {
        ThemeCard(padding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 20.dp)) {
            Text(stringResource(R.string.theme_settings_schedule_title), color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.W700)
            Spacer(Modifier.height(4.dp))
            Text(
                if (enabled) stringResource(R.string.theme_settings_schedule_subtitle_enabled)
                else stringResource(R.string.theme_settings_schedule_subtitle_disabled),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(12.dp))
            TimeRow(
                icon = Symbols.bedtime,
                label = stringResource(R.string.theme_settings_schedule_dark_from),
                time = schedule.darkStart,
                enabled = enabled,
                onClick = { editing = true },
            )
            Spacer(Modifier.height(8.dp))
            TimeRow(
                icon = Symbols.wb_sunny,
                label = stringResource(R.string.theme_settings_schedule_light_from),
                time = schedule.darkEnd,
                enabled = enabled,
                onClick = { editing = false },
            )
        }
    }

    editing?.let { isDark ->
        val initial = if (isDark) schedule.darkStart else schedule.darkEnd
        TimePickerDialog(
            initial = initial,
            onDismiss = { editing = null },
            onConfirm = { picked ->
                val updated = if (isDark) {
                    schedule.copy(darkStart = picked)
                } else {
                    schedule.copy(darkEnd = picked)
                }
                ThemeConfig.applySchedule(updated)
                scope.launch { ThemeConfig.persist(context) }
                editing = null
            },
        )
    }
}

@Composable
private fun RadioTile(
    icon: Int,
    label: String,
    selected: Boolean,
    onTapAt: (Offset) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var rootOffset by remember { mutableStateOf(Offset.Zero) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .onGloballyPositioned { rootOffset = it.boundsInRoot().topLeft }
            .pointerInput(selected) {
                detectTapGestures(onTap = { local -> onTapAt(rootOffset + local) })
            }
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(icon, color = cs.onSurface, size = 22.dp, weight = 500)
        Spacer(Modifier.width(14.dp))
        Text(label, modifier = Modifier.weight(1f), color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.W500)
        SymbolIcon(
            codepoint = if (selected) Symbols.radio_button_checked else Symbols.radio_button_unchecked,
            color = if (selected) cs.primary else cs.outline,
            size = 22.dp,
            fill = selected,
        )
    }
}

@Composable
private fun TimeRow(
    icon: Int,
    label: String,
    time: DayTime,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cs.surfaceContainerHighest)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolIcon(icon, color = cs.onSurface, size = 22.dp, weight = 500)
        Spacer(Modifier.width(12.dp))
        Text(label, modifier = Modifier.weight(1f), color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.W500)
        Text(time.format(), color = cs.primary, fontSize = 16.sp, fontWeight = FontWeight.W700)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(
    initial: DayTime,
    onDismiss: () -> Unit,
    onConfirm: (DayTime) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onConfirm(DayTime(state.hour, state.minute)) }) {
                Text(stringResource(R.string.login_done))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.spoof_dialog_cancel)) }
        },
        text = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = state)
            }
        },
    )
}
