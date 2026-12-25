package pw.komet.app.frontend.settings

import pw.komet.app.frontend.widgets.Haptics
import androidx.compose.ui.platform.LocalView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.storage.CachePlan
import pw.komet.app.data.storage.StorageCategory
import pw.komet.app.data.storage.StorageJanitor
import pw.komet.app.data.storage.StorageLimit
import pw.komet.app.data.storage.StorageReport
import pw.komet.app.frontend.widgets.KometTopBar
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SettingsCard
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.formatBytes
import java.text.NumberFormat
import kotlin.math.roundToLong

/**
 * Port of `storage_screen.dart`: how much Komet takes, split by what it is, with the
 * categories ticked for clearing (all of them at first) and the cache limit. The numbers count
 * up from zero and the bar sweeps in over 1.1 s while the rows rise in one after another; a
 * cleared category's row folds away and the bar settles over 480 ms.
 */
@Composable
fun StorageScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showNotification = LocalShowNotification.current
    val haptics = LocalView.current
    var report by remember { mutableStateOf<StorageReport?>(null) }
    var failed by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf(*StorageCategory.entries.filter { it.clearable }.toTypedArray()) }
    var limitIndex by remember { mutableIntStateOf(StorageLimit.presetIndex(StorageLimit.get(context))) }
    val clearFailed = stringResource(R.string.storage_clear_failed)

    LaunchedEffect(Unit) {
        runCatching { StorageJanitor.scan(context) }
            .onSuccess { report = it }
            .onFailure { failed = true }
    }

    fun clear() {
        val current = report ?: return
        val categories = selected.filter { current.of(it) > 0 }.toSet()
        if (categories.isEmpty() || clearing) return
        clearing = true
        scope.launch {
            runCatching { StorageJanitor.clear(context, categories) }
                .onSuccess { (freed, after) ->
                    report = after
                    showNotification(context.getString(R.string.storage_cleared, bytesText(context, freed)))
                }
                .onFailure { showNotification(clearFailed) }
            clearing = false
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).statusBarsPadding()) {
        KometTopBar(title = stringResource(R.string.storage_title), onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        ) {
            SettingsCard {
                Box(Modifier.fillMaxWidth().padding(20.dp).animateContentSize(tween(360, easing = EaseOutCubic))) {
                    val shown = report
                    when {
                        shown != null -> UsagePanel(
                            report = shown,
                            selected = selected,
                            clearing = clearing,
                            onToggle = { category ->
                                Haptics.handleMove(haptics)
                                if (!selected.remove(category)) selected.add(category)
                            },
                            onClear = ::clear,
                        )
                        failed -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.storage_scan_failed), color = cs.onSurfaceVariant, fontSize = 14.sp)
                        }
                        else -> Row(
                            Modifier.fillMaxWidth().height(160.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = cs.onSurfaceVariant, strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.storage_scanning), color = cs.onSurfaceVariant, fontSize = 14.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.storage_limit_title),
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                color = cs.onSurfaceVariant,
                fontSize = 13.sp,
                fontWeight = FontWeight.W600,
            )
            SettingsCard {
                LimitPicker(
                    index = limitIndex,
                    onChange = { index ->
                        if (index != limitIndex) {
                            Haptics.handleMove(haptics)
                            limitIndex = index
                        }
                    },
                    onChangeEnd = {
                        StorageLimit.set(context, StorageLimit.presets[limitIndex])
                        scope.launch { runCatching { StorageJanitor.trim(context) }.onSuccess { report = it } }
                    },
                )
            }
        }
    }
}

private val LightPalette = listOf(Color(0xFF2A78D6), Color(0xFFEB6834), Color(0xFF1BAF7A), Color(0xFFEDA100), Color(0xFFE87BA4))
private val DarkPalette = listOf(Color(0xFF3987E5), Color(0xFFD95926), Color(0xFF199E70), Color(0xFFC98500), Color(0xFFD55181))

/** The original's series, by the place each category has in its list (kept media gone). */
@Composable
private fun categoryColor(category: StorageCategory): Color {
    val cs = MaterialTheme.colorScheme
    if (!category.clearable) return cs.outline
    val dark = cs.surface.red + cs.surface.green + cs.surface.blue < 1.5f
    return (if (dark) DarkPalette else LightPalette)[category.ordinal]
}

@Composable
private fun categoryLabel(category: StorageCategory): String = stringResource(
    when (category) {
        StorageCategory.PHOTOS -> R.string.storage_category_photos
        StorageCategory.VIDEOS -> R.string.storage_category_videos
        StorageCategory.FILES -> R.string.storage_category_files
        StorageCategory.VOICE -> R.string.storage_category_voice
        StorageCategory.STICKERS -> R.string.storage_category_stickers
        StorageCategory.DATABASE -> R.string.storage_category_database
    },
)

@Composable
private fun shareLabel(bytes: Long, total: Long): String {
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0]
    val share = if (total == 0L) 0.0 else bytes.toDouble() / total
    val format = (if (locale != null) NumberFormat.getPercentInstance(locale) else NumberFormat.getPercentInstance())
    format.maximumFractionDigits = if (share > 0 && share < 0.01) 1 else 0
    return format.format(share)
}

private fun bytesText(context: android.content.Context, value: Long): String = when {
    value < 1024L -> context.getString(R.string.size_bytes, value.coerceAtLeast(0L))
    value < 1024L * 1024L -> context.getString(R.string.size_kilobytes, value / 1024.0)
    value < 1024L * 1024L * 1024L -> context.getString(R.string.size_megabytes, value / 1024.0 / 1024.0)
    else -> context.getString(R.string.size_gigabytes, value / 1024.0 / 1024.0 / 1024.0)
}

private const val REVEAL_MILLIS = 1100
private const val CHANGE_MILLIS = 480

/** A byte count that runs from zero (or from what it showed) to [bytes]. */
@Composable
private fun countingBytes(bytes: Long): Long {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(bytes) { shown.animateTo(bytes.toFloat(), tween(REVEAL_MILLIS, easing = EaseOutCubic)) }
    return shown.value.roundToLong()
}

@Composable
private fun UsagePanel(
    report: StorageReport,
    selected: List<StorageCategory>,
    clearing: Boolean,
    onToggle: (StorageCategory) -> Unit,
    onClear: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(REVEAL_MILLIS)) }
    val total = report.total
    val selectedBytes = selected.filter { it.clearable }.sumOf { report.of(it) }

    Column(Modifier.fillMaxWidth()) {
        Text(
            formatBytes(countingBytes(total)),
            color = cs.onSurface,
            fontSize = 48.sp,
            lineHeight = 52.8.sp,
            fontWeight = FontWeight.W600,
        )
        Spacer(Modifier.height(2.dp))
        Text(stringResource(R.string.storage_total_caption), color = cs.onSurfaceVariant, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))
        UsageBar(report) { EaseOutCubic.transform((reveal.value / 0.7f).coerceIn(0f, 1f)) }
        Spacer(Modifier.height(10.dp))
        var shown = 0
        StorageCategory.entries.forEach { category ->
            val bytes = report.of(category)
            val order = if (bytes > 0) shown++ else shown
            AnimatedVisibility(
                visible = bytes > 0,
                enter = EnterTransition.None,
                exit = shrinkVertically(tween(CHANGE_MILLIS, easing = EaseOutCubic)) + fadeOut(tween(CHANGE_MILLIS)),
            ) {
                val start = (0.18f + order * 0.08f).coerceIn(0f, 0.7f)
                UsageRow(
                    category = category,
                    bytes = bytes,
                    total = total,
                    selected = category in selected,
                    onToggle = if (category.clearable && !clearing) ({ onToggle(category) }) else null,
                    modifier = Modifier.graphicsLayer {
                        val t = EaseOutCubic.transform(((reveal.value - start) / 0.4f).coerceIn(0f, 1f))
                        alpha = t
                        translationY = (1f - t) * size.height * 0.35f
                    },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onClear,
            enabled = selectedBytes > 0 && !clearing,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 14.dp),
        ) {
            if (clearing) {
                CircularProgressIndicator(Modifier.size(20.dp), color = cs.onPrimary, strokeWidth = 2.dp)
            } else {
                Text(
                    when {
                        report.cache == 0L -> stringResource(R.string.storage_empty)
                        selectedBytes == 0L -> stringResource(R.string.storage_nothing_selected)
                        else -> stringResource(R.string.storage_clear, formatBytes(selectedBytes))
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.W600,
                )
            }
        }
    }
}

@Composable
private fun UsageBar(report: StorageReport, sweep: () -> Float) {
    val density = LocalDensity.current
    val categories = StorageCategory.entries
    val sizes = categories.map { report.of(it) }
    val colors = categories.map { categoryColor(it) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(BAR_HEIGHT).clip(RoundedCornerShape(BAR_HEIGHT / 2))) {
        val full = with(density) { maxWidth.toPx() }
        val gap = with(density) { BAR_GAP.toPx() }
        val minPart = with(density) { BAR_MIN_PART.toPx() }
        val visibleCount = sizes.count { it > 0 }
        val usable = (full - gap * (visibleCount - 1).coerceAtLeast(0)).coerceAtLeast(0f)
        val widths = CachePlan.barWidths(sizes, usable, minPart).mapIndexed { index, width ->
            animateFloatAsState(width, tween(CHANGE_MILLIS, easing = EaseOutCubic), label = "bar$index").value
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                val limit = size.width * sweep()
                var x = 0f
                var seen = false
                widths.forEachIndexed { index, width ->
                    if (width <= 0.5f) return@forEachIndexed
                    if (seen) x += gap
                    seen = true
                    val right = (x + width).coerceAtMost(limit)
                    if (right > x) drawRect(colors[index], topLeft = Offset(x, 0f), size = Size(right - x, size.height))
                    x += width
                }
            },
        )
    }
}

private val BAR_HEIGHT = 8.dp
private val BAR_GAP = 2.dp
private val BAR_MIN_PART = 3.dp

@Composable
private fun UsageRow(
    category: StorageCategory,
    bytes: Long,
    total: Long,
    selected: Boolean,
    onToggle: (() -> Unit)?,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val shown = countingBytes(bytes)
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(if (onToggle != null) Modifier.clickable(onClick = onToggle) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
            if (category.clearable) {
                Checkbox(checked = selected, onCheckedChange = onToggle?.let { toggle -> { toggle() } })
            } else {
                SymbolIcon(Symbols.lock, color = cs.onSurfaceVariant, size = 20.dp)
            }
        }
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(categoryColor(category)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(categoryLabel(category), color = cs.onSurface, fontSize = 15.5.sp, fontWeight = FontWeight.W500)
            if (category == StorageCategory.DATABASE) {
                Text(
                    stringResource(R.string.storage_category_database_hint),
                    color = cs.onSurfaceVariant,
                    fontSize = 12.5.sp,
                    lineHeight = 16.25.sp,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                formatBytes(shown),
                color = cs.onSurface,
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.W600, fontFeatureSettings = "tnum"),
            )
            Text(
                shareLabel(shown, total),
                color = cs.onSurfaceVariant,
                style = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun LimitPicker(index: Int, onChange: (Int) -> Unit, onChangeEnd: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val presets = StorageLimit.presets
    @Composable
    fun label(bytes: Long) =
        if (bytes == StorageLimit.UNLIMITED) stringResource(R.string.storage_limit_unlimited) else formatBytes(bytes)

    Column(Modifier.fillMaxWidth().padding(20.dp)) {
        Text(label(presets[index]), color = cs.onSurface, fontSize = 20.sp, fontWeight = FontWeight.W700)
        Spacer(Modifier.height(4.dp))
        Slider(
            value = index.toFloat(),
            onValueChange = { onChange(it.roundToLong().toInt()) },
            onValueChangeFinished = onChangeEnd,
            valueRange = 0f..presets.lastIndex.toFloat(),
            steps = presets.size - 2,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label(presets.first()), color = cs.onSurfaceVariant, fontSize = 11.sp)
            Text(label(presets.last()), color = cs.onSurfaceVariant, fontSize = 11.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.storage_limit_hint),
            color = cs.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 17.55.sp,
        )
    }
}
