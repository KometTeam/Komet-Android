package pw.komet.app.frontend.chats.chat.attach.video

import pw.komet.app.frontend.widgets.TraceOverlay
import pw.komet.app.frontend.widgets.safeBarsPadding
import pw.komet.app.frontend.lock.fillScreen
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.activity.compose.BackHandler
import pw.komet.app.R
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.video.VideoCrop
import pw.komet.app.data.media.video.VideoGeometry
import pw.komet.app.data.media.video.VideoSizing
import pw.komet.app.frontend.chats.chat.attach.clickableNoRipple
import pw.komet.app.frontend.chats.chat.attach.crop.CropWorkspace
import pw.komet.app.frontend.chats.chat.attach.edit.AdjustSliders
import pw.komet.app.frontend.chats.chat.attach.edit.BarAction
import pw.komet.app.frontend.chats.chat.attach.edit.EditMark
import pw.komet.app.frontend.chats.chat.attach.edit.EditorActionBar
import pw.komet.app.frontend.chats.chat.attach.edit.MarkupPainter
import pw.komet.app.frontend.chats.chat.attach.edit.MarkupWorkspace
import pw.komet.app.frontend.chats.chat.attach.edit.rememberMarkupLayout
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * The editors a video preview opens, the original's `video_editor.dart`: each works on one
 * still of the video and hands back an instruction, never a file.
 */
@Composable
internal fun VideoCropDialog(
    frame: ImageBitmap,
    adjust: ColorAdjust,
    initial: VideoCrop?,
    accent: Color,
    onDone: (VideoCrop?) -> Unit,
    onClose: () -> Unit,
) {
    EditorWindow(onClose) {
        CropWorkspace(
            image = frame,
            initial = initial?.state,
            accent = accent,
            busy = false,
            onCancel = onClose,
            colorFilter = adjust.colorFilter(),
            onApply = { state, viewport, changed, identity ->
                when {
                    !changed && !identity -> onClose()
                    identity -> onDone(null)
                    else -> onDone(VideoCrop(state, viewport.width, viewport.height))
                }
            },
        )
    }
}

@Composable
internal fun VideoDrawDialog(
    frame: ImageBitmap,
    geometry: VideoGeometry,
    adjust: ColorAdjust,
    initialMarks: List<EditMark>,
    accent: Color,
    onDone: (List<EditMark>, Size) -> Unit,
    onClose: () -> Unit,
) {
    EditorWindow(onClose) {
        MarkupWorkspace(
            aspect = aspectOf(geometry),
            initialMarks = initialMarks,
            accent = accent,
            busy = false,
            drawBackground = { drawVideoStill(frame, geometry, adjust) },
            onClose = onClose,
            onApply = { result -> onDone(result.marks, result.canvas) },
        )
    }
}

/** The original's `VideoAdjustEditor`: the six sliders only — blur and curves are photo tools. */
@Composable
internal fun VideoAdjustDialog(
    frame: ImageBitmap,
    geometry: VideoGeometry,
    initial: ColorAdjust,
    marks: List<EditMark>,
    marksCanvas: Size,
    accent: Color,
    onDone: (ColorAdjust) -> Unit,
    onClose: () -> Unit,
) {
    EditorWindow(onClose) {
        var adjust by remember { mutableStateOf(initial) }
        val painter = rememberStillPainter()
        Column(Modifier.fillMaxSize().safeBarsPadding()) {
            StillBox(Modifier.weight(1f).fillMaxWidth(), aspectOf(geometry)) {
                drawVideoStill(frame, geometry, adjust, marks, marksCanvas, painter)
            }
            AdjustSliders(adjust) { adjust = it }
            EditorActionBar(accent = accent, busy = false, onCancel = onClose, onDone = { onDone(adjust) }) {
                SymbolIcon(Symbols.tune, color = accent, size = 24.dp)
            }
        }
    }
}

/** The original's `VideoQualityEditor`: the steps below the video's own size, and what each weighs. */
@Composable
internal fun VideoQualityDialog(
    frame: ImageBitmap,
    geometry: VideoGeometry,
    adjust: ColorAdjust,
    marks: List<EditMark>,
    marksCanvas: Size,
    selected: Int,
    fps: Float,
    durationMs: Long,
    title: String,
    accent: Color,
    onDone: (Int) -> Unit,
    onClose: () -> Unit,
) {
    EditorWindow(onClose) {
        val options = remember(geometry) { VideoSizing.qualityOptions(geometry.naturalShortSide) }
        var index by remember { mutableIntStateOf(options.indexOf(selected).coerceAtLeast(0)) }
        val output = geometry.outputSize(options[index])
        val painter = rememberStillPainter()
        val inset = qualityInset()
        Column(Modifier.fillMaxSize().safeBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clickableNoRipple(onClose), contentAlignment = Alignment.Center) {
                    SymbolIcon(Symbols.arrow_back, color = Color.White, size = 24.dp)
                }
                VideoHeaderTitle(
                    title = title,
                    output = output,
                    durationMs = durationMs,
                    bytes = VideoSizing.estimatedBytes(output, fps, durationMs),
                    modifier = Modifier.weight(1f).padding(end = 56.dp),
                )
            }
            StillBox(Modifier.weight(1f).fillMaxWidth(), aspectOf(geometry)) {
                drawVideoStill(frame, geometry, adjust, marks, marksCanvas, painter)
            }
            Row(Modifier.fillMaxWidth().padding(start = inset, top = 8.dp, end = inset)) {
                QualityLabel(stringResource(R.string.video_editor_quality_low), TextAlign.Start, Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                QualityLabel(stringResource(R.string.video_editor_quality_high), TextAlign.End, Modifier.weight(1f))
            }
            QualitySlider(count = options.size, index = index, inset = inset, accent = accent) { index = it }
            Row(Modifier.fillMaxWidth()) {
                BarAction(stringResource(R.string.photo_editor_cancel), Color.White, FontWeight.W400, onClose)
                Spacer(Modifier.weight(1f))
                BarAction(stringResource(R.string.photo_editor_done), accent, FontWeight.W600) { onDone(options[index]) }
            }
        }
    }
}

@Composable
private fun QualityLabel(text: String, align: TextAlign, modifier: Modifier) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.7f),
        fontSize = 14.sp,
        lineHeight = 18.sp,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** A full-screen black window above the preview, as the original's pushed editor routes. */
@Composable
private fun EditorWindow(onClose: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            dismissOnBackPress = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        TraceOverlay("VideoEditor")
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { dialogWindow?.let { fillScreen(it, light = false) } }
        BackHandler(onBack = onClose)
        Box(Modifier.fillMaxSize().background(Color.Black), content = content)
    }
}

/** The still at the shape the video comes out in, centred in what is left of the screen. */
@Composable
private fun StillBox(
    modifier: Modifier,
    aspect: Float,
    draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val width = if (maxWidth / maxHeight > aspect) maxHeight * aspect else maxWidth
        Canvas(Modifier.size(width, width / aspect), onDraw = draw)
    }
}

@Composable
private fun rememberStillPainter(): MarkupPainter {
    val layout = rememberMarkupLayout()
    return remember(layout) { MarkupPainter(layout) }
}

private fun aspectOf(geometry: VideoGeometry): Float =
    if (geometry.naturalHeight > 0f) geometry.naturalWidth / geometry.naturalHeight else 1f
