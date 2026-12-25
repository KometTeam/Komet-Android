package pw.komet.app.frontend.chats.chat.attach.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pw.komet.app.R
import pw.komet.app.data.media.edit.BlurMask
import pw.komet.app.data.media.edit.BlurMode
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.edit.CurvePoint
import pw.komet.app.data.media.edit.ToneCurves
import pw.komet.app.frontend.chats.chat.attach.EditorPanel
import pw.komet.app.frontend.chats.chat.attach.clickableNoRipple
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import kotlin.math.min

/** The six sliders, the original's `AdjustSliders`. */
@Composable
internal fun AdjustSliders(adjust: ColorAdjust, onChange: (ColorAdjust) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        AdjustSlider(stringResource(R.string.photo_editor_enhance), adjust.enhance, 0f) {
            onChange(adjust.copy(enhance = it))
        }
        AdjustSlider(stringResource(R.string.photo_editor_exposure), adjust.exposure, -1f) {
            onChange(adjust.copy(exposure = it))
        }
        AdjustSlider(stringResource(R.string.photo_editor_contrast), adjust.contrast, -1f) {
            onChange(adjust.copy(contrast = it))
        }
        AdjustSlider(stringResource(R.string.photo_editor_saturation), adjust.saturation, -1f) {
            onChange(adjust.copy(saturation = it))
        }
        AdjustSlider(stringResource(R.string.photo_editor_warmth), adjust.warmth, -1f) {
            onChange(adjust.copy(warmth = it))
        }
        AdjustSlider(stringResource(R.string.photo_editor_vignette), adjust.vignette, 0f) {
            onChange(adjust.copy(vignette = it))
        }
    }
}

@Composable
private fun AdjustSlider(label: String, value: Float, minimum: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 13.sp,
            lineHeight = 18.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(104.dp),
        )
        EditorSlider(
            value = value,
            minimum = minimum,
            maximum = 1f,
            onChange = onChange,
            modifier = Modifier.weight(1f),
            height = 18.dp,
        )
    }
}

@Composable
internal fun BlurOptions(mode: BlurMode, accent: Color, onPick: (BlurMode) -> Unit) {
    OptionRow {
        BlurOption(stringResource(R.string.photo_editor_blur_off), Symbols.block, mode == BlurMode.Off, accent) {
            onPick(BlurMode.Off)
        }
        BlurOption(
            stringResource(R.string.photo_editor_blur_radial),
            Symbols.blur_circular,
            mode == BlurMode.Radial,
            accent,
        ) { onPick(BlurMode.Radial) }
        BlurOption(
            stringResource(R.string.photo_editor_blur_linear),
            Symbols.blur_linear,
            mode == BlurMode.Linear,
            accent,
        ) { onPick(BlurMode.Linear) }
    }
}

@Composable
private fun BlurOption(label: String, icon: Int, selected: Boolean, accent: Color, onTap: () -> Unit) {
    Column(Modifier.clickableNoRipple(onTap), horizontalAlignment = Alignment.CenterHorizontally) {
        SymbolIcon(icon, color = if (selected) accent else Color.White, size = 30.dp)
        Spacer(Modifier.height(6.dp))
        OptionLabel(label, if (selected) accent else Color.White.copy(alpha = 0.7f))
    }
}

@Composable
internal fun ChannelOptions(channel: Int, onPick: (Int) -> Unit) {
    val labels = listOf(
        stringResource(R.string.photo_editor_channel_all),
        stringResource(R.string.photo_editor_channel_red),
        stringResource(R.string.photo_editor_channel_green),
        stringResource(R.string.photo_editor_channel_blue),
    )
    OptionRow {
        labels.forEachIndexed { index, label ->
            val color = channelColor(index)
            Column(
                Modifier.clickableNoRipple { onPick(index) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(28.dp).border(2.dp, color, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (channel == index) Box(Modifier.size(12.dp).background(color, CircleShape))
                }
                Spacer(Modifier.height(6.dp))
                OptionLabel(label, if (channel == index) color else Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

@Composable
private fun OptionRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(110.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun OptionLabel(text: String, color: Color) {
    Text(text = text, color = color, fontSize = 12.sp, lineHeight = 16.sp)
}

@Composable
internal fun AdjustBottomBar(
    tab: AdjustTab,
    accent: Color,
    busy: Boolean,
    onCancel: () -> Unit,
    onTab: (AdjustTab) -> Unit,
    onDone: () -> Unit,
) {
    EditorActionBar(accent = accent, busy = busy, onCancel = onCancel, onDone = onDone) {
        TabIcon(Symbols.tune, tab == AdjustTab.Adjust, accent) { onTab(AdjustTab.Adjust) }
        Spacer(Modifier.width(26.dp))
        TabIcon(Symbols.water_drop, tab == AdjustTab.Blur, accent) { onTab(AdjustTab.Blur) }
        Spacer(Modifier.width(26.dp))
        TabIcon(Symbols.show_chart, tab == AdjustTab.Curves, accent) { onTab(AdjustTab.Curves) }
    }
}

/** CANCEL, whatever the editor puts in the middle, DONE — the bar the adjust editors share. */
@Composable
internal fun EditorActionBar(
    accent: Color,
    busy: Boolean,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    center: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().background(EditorPanel).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarAction(stringResource(R.string.photo_editor_cancel), Color.White, FontWeight.W400, onCancel)
        Spacer(Modifier.weight(1f))
        center()
        Spacer(Modifier.weight(1f))
        BarAction(
            text = stringResource(R.string.photo_editor_done),
            color = if (busy) Color.White.copy(alpha = 0.38f) else accent,
            weight = FontWeight.W600,
            onTap = { if (!busy) onDone() },
        )
    }
}

@Composable
internal fun BarAction(text: String, color: Color, weight: FontWeight, onTap: () -> Unit) {
    Box(
        Modifier
            .clickableNoRipple(onTap)
            .defaultMinSize(minWidth = 64.dp, minHeight = 40.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = color, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = weight)
    }
}

@Composable
internal fun TabIcon(icon: Int, selected: Boolean, accent: Color, onTap: () -> Unit) {
    Box(Modifier.size(48.dp).clickableNoRipple(onTap), contentAlignment = Alignment.Center) {
        SymbolIcon(icon, color = if (selected) accent else Color.White, size = 24.dp)
    }
}

internal fun channelColor(channel: Int): Color = when (channel) {
    ToneCurves.CHANNEL_RED -> Color(0xFFFF4D4D)
    ToneCurves.CHANNEL_GREEN -> Color(0xFF45D964)
    ToneCurves.CHANNEL_BLUE -> Color(0xFF4D9DFF)
    else -> Color.White
}

/** The original's `_BlurGuidePainter`, in dp: dashed rings or bands, and the centre knob. */
internal fun DrawScope.drawBlurGuides(mask: BlurMask, area: Size) {
    clipRect(0f, 0f, area.width, area.height) {
        val center = Offset(mask.centerX * area.width, mask.centerY * area.height)
        val line = Stroke(width = 1.5f)
        if (mask.mode == BlurMode.Radial) {
            val shortest = min(area.width, area.height)
            dashedCircle(center, mask.inner * shortest, line)
            dashedCircle(center, mask.outer * shortest, line)
        } else {
            val dashes = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))
            listOf(-mask.outer, -mask.inner, mask.inner, mask.outer).forEach { band ->
                val y = center.y + band * area.height
                drawLine(
                    color = Color.White,
                    start = Offset(center.x - GUIDE_REACH, y),
                    end = Offset(center.x + GUIDE_REACH, y),
                    strokeWidth = 1.5f,
                    pathEffect = dashes,
                )
            }
        }
        drawCircle(Color.White, radius = 9f, center = center)
        drawCircle(Color.Black.copy(alpha = 0.26f), radius = 9f, center = center, style = Stroke(width = 1f))
    }
}

private fun DrawScope.dashedCircle(center: Offset, radius: Float, stroke: Stroke) {
    if (radius <= 1f) return
    val sweep = 360f / CIRCLE_SEGMENTS
    for (segment in 0 until CIRCLE_SEGMENTS step 2) {
        drawArc(
            color = Color.White,
            startAngle = segment * sweep,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = stroke,
        )
    }
}

/** The original's `_CurvePainter`, in dp: thirds, the polyline and its points. */
internal fun DrawScope.drawCurve(points: List<CurvePoint>, color: Color, area: Size) {
    clipRect(0f, 0f, area.width, area.height) {
        val grid = Color.White.copy(alpha = 0.22f)
        for (step in 1..2) {
            val x = area.width * step / 3f
            val y = area.height * step / 3f
            drawLine(grid, Offset(x, 0f), Offset(x, area.height), strokeWidth = 0.7f)
            drawLine(grid, Offset(0f, y), Offset(area.width, y), strokeWidth = 0.7f)
        }
        fun on(point: CurvePoint) = Offset(point.x * area.width, (1f - point.y) * area.height)
        val path = Path()
        points.forEachIndexed { index, point ->
            val at = on(point)
            if (index == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
        }
        drawPath(path, color, style = Stroke(width = 2f))
        points.forEach { point ->
            drawCircle(color, radius = 6f, center = on(point))
            drawCircle(Color.White, radius = 6f, center = on(point), style = Stroke(width = 2f))
        }
    }
}

private const val CIRCLE_SEGMENTS = 48
private const val GUIDE_REACH = 4000f
