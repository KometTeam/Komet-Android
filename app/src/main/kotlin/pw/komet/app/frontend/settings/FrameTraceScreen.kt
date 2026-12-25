package pw.komet.app.frontend.settings

import android.net.Uri
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.io.IOException
import androidx.core.os.ConfigurationCompat
import androidx.compose.ui.platform.LocalConfiguration
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.core.diagnostics.FrameReport
import pw.komet.app.core.diagnostics.FrameTracer
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.TraceScroll

@Composable
internal fun FrameTraceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val notify = LocalShowNotification.current
    val saved = stringResource(R.string.frame_trace_exported)
    val failed = stringResource(R.string.frame_trace_export_failed)
    val report = FrameTracer.report
    val status = FrameTracer.status
    var pending by remember { mutableStateOf<FrameReport?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        val snapshot = pending ?: FrameTracer.report
        pending = null
        if (uri != null && snapshot != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: return@withContext false
                    stream.bufferedWriter().use { it.write(FrameTracer.json.encodeToString(snapshot)) }
                    true
                } catch (_: IOException) { false }
                  catch (_: SecurityException) { false }
            }
            notify(if (ok) saved else failed)
        }
    }
    LaunchedEffect(context) { FrameTracer.load(context) }
    FrameTraceContent(
        report, status, supported = Build.VERSION.SDK_INT >= 24, canRecord = activity != null,
        onBack = onBack,
        onRecord = {
            if (status == FrameTracer.Status.Recording) FrameTracer.stop()
            else if (Build.VERSION.SDK_INT >= 24) activity?.window?.let(FrameTracer::start)
        },
        onExport = { snapshot ->
            pending = snapshot
            export.launch("komet-frames-${snapshot.startedAtEpochMs}.json")
        },
    )
}

@Composable
private fun FrameTraceContent(
    report: FrameReport?, status: FrameTracer.Status, supported: Boolean, canRecord: Boolean,
    onBack: () -> Unit, onRecord: () -> Unit, onExport: (FrameReport) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    TraceScroll(FrameTracer.ROUTE, list)
    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        val back = stringResource(R.string.tab_bar_back)
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                SymbolIcon(Symbols.arrow_back, cs.onSurface, Modifier.clearAndSetSemantics { contentDescription = back })
            }
            Text(stringResource(R.string.frame_trace_title), Modifier.padding(start = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
        }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("controls") {
                TracePanel {
                    Text(stringResource(when {
                        !supported -> R.string.frame_trace_unsupported
                        status == FrameTracer.Status.Recording -> R.string.frame_trace_recording
                        else -> R.string.frame_trace_hint
                    }), style = MaterialTheme.typography.bodyMedium)
                    if (supported) Button(
                        onClick = onRecord,
                        enabled = canRecord && status != FrameTracer.Status.Saving,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(when (status) {
                            FrameTracer.Status.Recording -> R.string.frame_trace_stop
                            FrameTracer.Status.Saving -> R.string.frame_trace_saving
                            else -> R.string.frame_trace_start
                        }))
                    }
                    if (status == FrameTracer.Status.SaveFailed)
                        Text(stringResource(R.string.frame_trace_store_failed), color = cs.error)
                }
            }
            if (report != null) {
                item("summary") { TraceOverview(report, onExport) }
                if (report.total.frames > 0) {
                    item("timeline") { FrameTimeline(report) }
                    item("screens") { ScreenRanking(report.screens) }
                    item("events") { SlowFrames(report) }
                }
                if (report.droppedMetricReports > 0 || report.omittedEvents > 0) item("missing") {
                    Text(stringResource(R.string.frame_trace_missing, report.droppedMetricReports, report.omittedEvents),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun TracePanel(color: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = color) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun TraceHeading(title: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun TraceOverview(report: FrameReport, onExport: (FrameReport) -> Unit) {
    val stats = report.total
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    val date = remember(report.startedAtEpochMs, locale) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale).format(Date(report.startedAtEpochMs))
    }
    TracePanel(MaterialTheme.colorScheme.secondaryContainer) {
        TraceHeading(stringResource(R.string.frame_trace_last))
        Text(stringResource(R.string.frame_trace_session, date, report.durationMs / 1000.0), style = MaterialTheme.typography.bodySmall)
        if (stats.frames == 0) {
            Text(stringResource(R.string.frame_trace_no_samples))
        } else {
            Text(stats.activeFps?.let { stringResource(R.string.frame_trace_fps, it) } ?: "—",
                style = MaterialTheme.typography.displaySmall)
            Text(stringResource(R.string.frame_trace_active_label), style = MaterialTheme.typography.labelLarge)
            HorizontalDivider()
            Text(stringResource(R.string.frame_trace_times, stats.meanFrameMs, stats.p95FrameMs, stats.worstFrameMs),
                style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.frame_trace_late_summary, stats.lateFrames, stats.frames, stats.meanOverrunMs),
                style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.frame_trace_cadence_hint), style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = { onExport(report) }) { Text(stringResource(R.string.frame_trace_export)) }
    }
}

@Composable
private fun SlowFrames(report: FrameReport) {
    val late = remember(report) { report.events.filter { it.overrunMs > 0 }.sortedByDescending { it.overrunMs }.take(5) }
    val gap = remember(report) { report.events.filter { it.cadenceGap }.maxByOrNull { it.frameIntervalMs ?: 0.0 } }
    TracePanel {
        TraceHeading(stringResource(R.string.frame_trace_events))
        if (late.isEmpty()) Text(stringResource(R.string.frame_trace_no_events), style = MaterialTheme.typography.bodyMedium)
        late.forEach { event ->
            Text(stringResource(R.string.frame_trace_event_row, event.atMs / 1000, screenLabel(event.screen),
                event.durationMs, event.budgetMs, event.overrunMs), style = MaterialTheme.typography.bodyMedium)
        }
        if (gap?.frameIntervalMs != null) {
            HorizontalDivider()
            Text(stringResource(R.string.frame_trace_largest_interval, gap.frameIntervalMs, screenLabel(gap.screen),
                gap.atMs / 1000), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun screenLabel(name: String): String = when (name) {
    FrameTracer.ROUTE -> stringResource(R.string.frame_trace_title)
    "Developer" -> stringResource(R.string.settings_developer)
    "Settings" -> stringResource(R.string.settings_title)
    "Appearance" -> stringResource(R.string.appearance_title)
    "ThemeSettings" -> stringResource(R.string.theme_settings_title)
    "ChatSettings" -> stringResource(R.string.chat_settings_title)
    "Devices" -> stringResource(R.string.devices_title)
    "Chat" -> stringResource(R.string.frame_trace_chat)
    "Chats" -> stringResource(R.string.chats_title)
    "Calls" -> stringResource(R.string.calls_title)
    "Contacts" -> stringResource(R.string.contacts_title)
    "Notifications", "NotificationSettings" -> stringResource(R.string.notifications_title)
    else -> name
}

@Preview(showBackground = true, locale = "ru", fontScale = 1.5f)
@Composable
private fun FrameTraceRecordingPreview() {
    MaterialTheme { FrameTraceContent(null, FrameTracer.Status.Recording, true, true, {}, {}, {}) }
}
