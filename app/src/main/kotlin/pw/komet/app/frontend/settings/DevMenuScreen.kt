package pw.komet.app.frontend.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import pw.komet.app.frontend.widgets.TraceScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.config.DevSettings
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.core.diagnostics.FrameTracer
import pw.komet.app.frontend.widgets.LocalScreenNavigator
import pw.komet.app.frontend.widgets.SettingsNavTile
import pw.komet.app.frontend.widgets.SettingsDivider
import pw.komet.app.frontend.widgets.SettingsToggleTile
import pw.komet.app.frontend.widgets.Symbols

@Composable
fun DevMenuScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navigator = LocalScreenNavigator.current

    val scroll = rememberScrollState()
    TraceScroll("Developer", scroll)
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.settings_developer), onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_debug),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                fontWeight = FontWeight.W600,
                modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
            )
            SettingsCard {
                SettingsToggleTile(
                    icon = Symbols.speed,
                    label = stringResource(R.string.settings_fps_overlay),
                    subtitle = stringResource(R.string.settings_fps_overlay_subtitle),
                    value = DevSettings.fpsOverlay,
                    onChanged = { v -> scope.launch { DevSettings.setFpsOverlay(context, v) } },
                )
                SettingsDivider()
                SettingsNavTile(
                    icon = Symbols.monitoring,
                    label = stringResource(R.string.frame_trace_title),
                    subtitle = stringResource(if (FrameTracer.status == FrameTracer.Status.Recording)
                        R.string.frame_trace_in_progress else R.string.frame_trace_entry),
                    isLast = true,
                    onTap = { navigator?.push(FrameTracer.ROUTE) { FrameTraceScreen(onBack = { navigator.pop() }) } },
                )
            }
        }
    }
}
