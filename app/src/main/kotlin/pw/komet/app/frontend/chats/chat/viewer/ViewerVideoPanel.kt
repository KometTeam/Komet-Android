package pw.komet.app.frontend.chats.chat.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialkolor.rememberDynamicColorScheme
import pw.komet.app.R
import pw.komet.app.frontend.chats.chat.attach.edit.EditorSlider
import pw.komet.app.frontend.widgets.LottieSlashIcon
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/** The original's `_VideoControlPanel`: volume, play and settings over a seek row. */
@Composable
internal fun ViewerVideoPanel(player: ViewerVideoPlayer, fallbackDurationMs: Long) {
    Column(Modifier.padding(start = 10.dp, top = 7.dp, end = 10.dp, bottom = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(48.dp)) {
            Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                LottieSlashIcon(
                    asset = VOLUME_ICON,
                    slashed = player.volume == 0f,
                    color = Color.White,
                    size = 20.dp,
                )
                EditorSlider(
                    value = player.volume,
                    minimum = 0f,
                    maximum = 1f,
                    onChange = player::changeVolume,
                    modifier = Modifier.width(112.dp),
                    thumbRadius = 5.dp,
                    height = SLIDER_HEIGHT,
                    inactiveColor = Color.White.copy(alpha = 0.3f),
                )
            }
            ViewerIconButton(
                icon = if (player.playing) Symbols.pause else Symbols.play_arrow,
                fill = true,
                onClick = player::togglePlay,
                modifier = Modifier.align(Alignment.Center),
            )
            VideoSettingsButton(player, Modifier.align(Alignment.CenterEnd))
        }
        VideoTimeline(player, fallbackDurationMs)
    }
}

@Composable
private fun VideoTimeline(player: ViewerVideoPlayer, fallbackDurationMs: Long) {
    val playing = player.playing
    LaunchedEffect(player, playing) {
        if (playing) player.follow()
    }
    var dragMs by remember { mutableStateOf<Float?>(null) }
    val durationMs = player.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
    val max = durationMs.toFloat()
    val position = player.positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = remember(position / 1000L) { formatViewerDuration(position) },
            color = Color.White,
            fontSize = 11.sp,
            modifier = Modifier.width(42.dp),
        )
        EditorSlider(
            value = if (max <= 0f) 0f else (dragMs ?: position.toFloat()).coerceIn(0f, max),
            minimum = 0f,
            maximum = if (max <= 0f) 1f else max,
            onChange = { if (max > 0f) dragMs = it },
            onChangeEnd = { value ->
                if (max > 0f) player.seekTo(value.toLong())
                dragMs = null
            },
            modifier = Modifier.weight(1f),
            thumbRadius = 5.dp,
            height = SLIDER_HEIGHT,
            inactiveColor = Color.White.copy(alpha = 0.3f),
        )
        Text(
            text = remember(durationMs) { formatViewerDuration(durationMs) },
            color = Color.White,
            fontSize = 11.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.width(42.dp),
        )
    }
}

@Composable
private fun VideoSettingsButton(player: ViewerVideoPlayer, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val scheme = rememberDynamicColorScheme(
        seedColor = MaterialTheme.colorScheme.primary,
        isDark = true,
        isAmoled = false,
    )
    Box(modifier) {
        ViewerIconButton(icon = Symbols.settings, onClick = { open = true })
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = scheme.surfaceContainerHigh,
            modifier = Modifier.widthIn(min = 112.dp),
        ) {
            MenuHeader(stringResource(R.string.video_viewer_speed))
            for (value in SPEEDS) {
                MenuChoice(speedLabel(value), selected = value == player.speed, accent = scheme.primary) {
                    open = false
                    player.changeSpeed(value)
                }
            }
            if (player.qualities.size > 1) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                MenuHeader(stringResource(R.string.video_viewer_quality))
                for (value in player.qualities) {
                    MenuChoice(value, selected = value == player.quality, accent = scheme.primary) {
                        open = false
                        player.changeQuality(value)
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuHeader(text: String) {
    Box(Modifier.height(38.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
        Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
    }
}

@Composable
private fun MenuChoice(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (selected) SymbolIcon(Symbols.check, color = accent, size = 18.dp)
    }
}

private fun speedLabel(value: Float): String = when {
    value == 1f -> "1.0x"
    value % 1f == 0f -> "${value.toInt()}x"
    else -> "${value}x"
}

internal fun formatViewerDuration(millis: Long): String {
    val seconds = millis / 1000L
    val minutes = seconds / 60L
    if (minutes >= 60L) return "%d:%02d:%02d".format(minutes / 60L, minutes % 60L, seconds % 60L)
    return "%02d:%02d".format(minutes, seconds % 60L)
}

private val SPEEDS = listOf(0.5f, 1f, 1.2f, 1.5f, 1.7f, 2f)
private val SLIDER_HEIGHT = 26.dp
private const val VOLUME_ICON = "lottie/ic_volume_on_to_off.json"
