package pw.komet.app.frontend.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pw.komet.app.R
import pw.komet.app.core.diagnostics.FrameReport
import pw.komet.app.core.diagnostics.TraceStats
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private data class ChartPoint(val second: Int, val peak: Double, val mean: Double? = null)

@Composable
internal fun FrameTimeline(report: FrameReport) {
    val legacy = report.schemaVersion < 2
    val points = remember(report) {
        if (legacy) {
            report.events.filter { it.overrunMs > 0 }.groupBy { (it.atMs / 1000).toInt() }
                .map { (second, events) -> ChartPoint(second, events.maxOf { it.overrunMs }) }
        } else report.seconds.map { ChartPoint(it.second, it.peakFrameMs, it.meanFrameMs) }
    }
    TracePanel {
        TraceHeading(stringResource(if (legacy) R.string.frame_trace_legacy_timeline else R.string.frame_trace_timeline))
        if (points.isEmpty()) {
            Text(stringResource(if (legacy) R.string.frame_trace_no_events else R.string.frame_trace_no_samples))
        } else {
            val peak = remember(points) { points.maxBy { it.peak } }
            val description = stringResource(R.string.frame_trace_chart_peak, peak.second, peak.peak)
            Text(stringResource(if (legacy) R.string.frame_trace_legacy_legend else R.string.frame_trace_legend),
                style = MaterialTheme.typography.bodySmall)
            val seconds = maxOf(ceil(report.durationMs / 1000.0).toInt(), points.maxOf { it.second } + 1)
            var cursor by rememberSaveable(report.startedAtEpochMs) { mutableIntStateOf(peak.second) }
            val selected = cursor.coerceIn(0, seconds - 1)
            TimePlot(points, seconds, if (legacy) null else selected)
            Text(description, style = MaterialTheme.typography.bodyMedium)
            if (!legacy && seconds > 1) {
                val sample = report.seconds.firstOrNull { it.second == selected }
                val detail = if (sample == null) stringResource(R.string.frame_trace_second_missing, selected)
                    else stringResource(R.string.frame_trace_second_detail, selected, sample.frames, sample.meanFrameMs, sample.peakFrameMs)
                val label = stringResource(R.string.frame_trace_second_choice)
                Slider(value = selected.toFloat(), onValueChange = { cursor = it.roundToInt() },
                    valueRange = 0f..(seconds - 1).toFloat(),
                    steps = (seconds - 2).coerceAtLeast(0),
                    modifier = Modifier.semantics {
                        contentDescription = label
                        stateDescription = detail
                    })
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun TimePlot(points: List<ChartPoint>, seconds: Int, selected: Int?) {
    val cs = MaterialTheme.colorScheme
    val maximum = remember(points) {
        val peak = points.maxOf { it.peak }.coerceAtLeast(1.0)
        val step = 10.0.pow(floor(log10(peak))) / 2
        ceil(peak / step) * step
    }
    val tickStyle = MaterialTheme.typography.labelSmall
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
        Text(stringResource(R.string.frame_trace_ms, maximum), style = tickStyle)
        Canvas(Modifier.fillMaxWidth().height(104.dp)) {
            val slot = size.width / seconds
            if (selected != null) drawRect(cs.primaryContainer, Offset(selected * slot, 0f), Size(slot, size.height))
            for (i in 0..2) {
                val y = size.height * i / 2
                drawLine(cs.outlineVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            val markWidth = minOf(slot * .72f, 14.dp.toPx())
            for (point in points) {
                val x = slot * (point.second + .5f)
                val peakY = size.height * (1f - (point.peak / maximum).toFloat())
                if (point.mean != null) {
                    val meanH = size.height * (point.mean / maximum).toFloat()
                    drawLine(cs.tertiary, Offset(x, peakY), Offset(x, size.height - meanH),
                        minOf(markWidth, 2.dp.toPx()))
                    drawRect(cs.primary, Offset(x - markWidth / 2, size.height - meanH), Size(markWidth, meanH))
                    val radius = minOf(markWidth / 2, 2.dp.toPx())
                    drawCircle(cs.tertiary, radius, Offset(x, peakY.coerceIn(radius, size.height - radius)))
                } else {
                    drawRect(cs.tertiary, Offset(x - markWidth / 2, peakY), Size(markWidth, size.height - peakY))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.frame_trace_seconds, 0), style = tickStyle)
            Text(stringResource(R.string.frame_trace_seconds, seconds), style = tickStyle)
        }
    }
}

private enum class RankMetric(@StringRes val title: Int, @StringRes val unit: Int) {
    Mean(R.string.frame_trace_sort_mean, R.string.frame_trace_overrun_ms),
    Peak(R.string.frame_trace_sort_peak, R.string.frame_trace_overrun_ms),
    Late(R.string.frame_trace_sort_late, R.string.frame_trace_percent);

    fun value(stats: TraceStats): Double = when (this) {
        Mean -> stats.meanOverrunMs
        Peak -> stats.maxOverrunMs
        Late -> 100.0 * stats.lateFrames / stats.frames.coerceAtLeast(1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreenRanking(screens: List<TraceStats>) {
    var metric by rememberSaveable { mutableStateOf(RankMetric.Mean) }
    val top = remember(screens, metric) {
        screens.sortedWith(compareByDescending<TraceStats> { metric.value(it) }
            .thenByDescending { it.lateFrames }.thenBy { it.screen }).take(5)
    }
    TracePanel {
        TraceHeading(stringResource(R.string.frame_trace_top_screens))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RankMetric.entries.forEach { option ->
                FilterChip(selected = metric == option, onClick = { metric = option },
                    label = { Text(stringResource(option.title)) })
            }
        }
        val maximum = top.firstOrNull()?.let(metric::value) ?: 0.0
        top.forEach { screen ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(screenLabel(screen.screen), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(metric.unit, metric.value(screen)), style = MaterialTheme.typography.labelLarge)
                }
                val shape = MaterialTheme.shapes.small
                Box(Modifier.fillMaxWidth().height(5.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                    if (maximum > 0.0) Spacer(Modifier.fillMaxHeight().fillMaxWidth((metric.value(screen) / maximum).toFloat())
                        .background(MaterialTheme.colorScheme.primary, shape))
                }
                Text(stringResource(R.string.frame_trace_screen_counts, screen.lateFrames, screen.frames),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun TimelinePreview() {
    MaterialTheme {
        TracePanel {
            TimePlot(listOf(ChartPoint(0, 12.0, 6.0), ChartPoint(1, 25.0, 8.0), ChartPoint(3, 10.0, 5.0)), 4, 1)
        }
    }
}
