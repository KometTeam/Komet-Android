package pw.komet.app.frontend.chats.chat.viewer

import androidx.compose.foundation.layout.WindowInsetsSides
import pw.komet.app.frontend.widgets.safeBarsPadding
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import pw.komet.app.R
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.format.formatClock
import pw.komet.app.ui.format.formatDateWords
import pw.komet.app.ui.format.isToday

/**
 * Everything drawn over the pages: close, the paging arrows and the bottom bar with the
 * caption or the video panel, the counter, the sent line and rotate. It fades out on a tap
 * on the media, as the original's chrome does.
 */
@Composable
internal fun BoxScope.ViewerChrome(
    state: MediaViewerState,
    player: ViewerVideoPlayer,
    haze: HazeState,
    saver: ViewerSaver,
    actions: MediaViewerActions,
    alpha: () -> Float,
    onClose: () -> Unit,
    onAction: (() -> Unit) -> Unit,
    onStep: (Int) -> Unit,
) {
    val item = state.current ?: return
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { this.alpha = alpha() },
    ) {
        if (state.index < state.items.size - 1) {
            PagingArrow(Symbols.chevron_left, Modifier.align(Alignment.CenterStart).safeBarsPadding(WindowInsetsSides.Start)) { onStep(1) }
        }
        if (state.index > 0) {
            PagingArrow(Symbols.chevron_right, Modifier.align(Alignment.CenterEnd).safeBarsPadding(WindowInsetsSides.End)) { onStep(-1) }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .safeBarsPadding(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                .padding(start = 8.dp, top = 8.dp, end = 8.dp),
        ) {
            ViewerIconButton(icon = Symbols.close, onClick = onClose)
            Spacer(Modifier.weight(1f))
            if (item.messageId.isNotEmpty()) {
                ViewerMenuButton(item, actions, onSaveAs = saver::saveAs, onAction = onAction)
            }
        }
        BottomBar(state, player, haze, saver, item, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun BottomBar(
    state: MediaViewerState,
    player: ViewerVideoPlayer,
    haze: HazeState,
    saver: ViewerSaver,
    item: ViewerMedia,
    modifier: Modifier,
) {
    val caption = state.captions[item.id]
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))))
            .safeBarsPadding(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
            .padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 10.dp),
    ) {
        if (item.isVideo) {
            GlassSurface(haze) {
                ViewerVideoPanel(player, fallbackDurationMs = item.media.durationMs)
                if (!caption.isNullOrEmpty()) {
                    HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.12f))
                    CaptionContent(caption)
                }
            }
            Spacer(Modifier.height(12.dp))
        } else if (!caption.isNullOrEmpty()) {
            GlassSurface(haze) { CaptionContent(caption) }
            Spacer(Modifier.height(12.dp))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) { Info(state, item) }
            if (!item.isVideo) {
                if (saver.saving) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { ViewerSpinner(20.dp) }
                } else {
                    ViewerIconButton(icon = Symbols.download, onClick = { saver.save(item) })
                }
            }
            ViewerIconButton(icon = Symbols.rotate_90_degrees_ccw, onClick = state::rotate)
        }
    }
}

@Composable
private fun Info(state: MediaViewerState, item: ViewerMedia) {
    if (item.messageId.isEmpty()) return
    Column {
        if (state.feedPending) {
            CounterShimmer()
        } else {
            Text(
                text = stringResource(R.string.media_viewer_counter, state.position, state.count),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = sentLine(state.senderName(item), item.time),
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun sentLine(sender: String, time: Long): String {
    val clock = formatClock(time)
    return if (isToday(time)) {
        stringResource(R.string.photo_viewer_sent_today, sender, clock)
    } else {
        stringResource(R.string.photo_viewer_sent_on, sender, formatDateWords(time), clock)
    }
}

@Composable
private fun CounterShimmer() {
    val pulse by rememberInfiniteTransition(label = "counter").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "counter",
    )
    Box(
        Modifier
            .size(width = 112.dp, height = 17.dp)
            .graphicsLayer { alpha = 0.25f + 0.35f * pulse }
            .background(Color.White, RoundedCornerShape(5.dp)),
    )
}

/**
 * The original's `_ViewerGlassSurface`: what lies under it blurred (`BackdropFilter` with
 * `AppFrost.panelSigma` = 24), then tinted black at 28% and edged in white. Flutter's blur takes
 * a sigma, Android's a radius, (σ − 0.5) / 0.57735. Below Android 12 Haze cannot blur and the
 * tint is drawn alone.
 */
@Composable
private fun GlassSurface(haze: HazeState, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(12.dp)
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(shape)
                .hazeEffect(state = haze, style = PanelFrost)
                .border(0.5.dp, Color.White.copy(alpha = 0.12f), shape),
        ) { content() }
    }
}

private val PanelFrost = HazeStyle(
    backgroundColor = Color.Black,
    tint = HazeTint(Color.Black.copy(alpha = 0.28f)),
    blurRadius = ((24f - 0.5f) / 0.57735f).dp,
    noiseFactor = 0f,
)

@Composable
private fun CaptionContent(caption: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 120.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(caption, color = Color.White, fontSize = 15.sp, lineHeight = 19.5.sp)
    }
}

@Composable
private fun PagingArrow(icon: Int, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .padding(horizontal = 12.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        SymbolIcon(icon, color = Color.White, size = 28.dp)
    }
}

/** Flutter's `IconButton`: a 48dp target round a 24dp icon with an unbounded ripple. */
@Composable
internal fun ViewerIconButton(icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier, fill: Boolean = false) {
    Box(
        modifier
            .size(48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 20.dp, color = Color.White),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(icon, color = Color.White, size = 24.dp, fill = fill)
    }
}
