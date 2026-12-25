package pw.komet.app.frontend.chats.chat.attach.video

import androidx.compose.foundation.layout.WindowInsetsSides
import pw.komet.app.frontend.widgets.safeBarsPadding
import android.content.Context
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.os.Build
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.PickedMediaStore
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.video.VideoGeometry
import pw.komet.app.data.media.video.VideoInfo
import pw.komet.app.data.media.video.VideoProbe
import pw.komet.app.data.media.video.VideoSizing
import pw.komet.app.frontend.chats.chat.attach.PreviewCaptionField
import pw.komet.app.frontend.chats.chat.attach.PreviewTool
import pw.komet.app.frontend.chats.chat.attach.PreviewToolbar
import pw.komet.app.frontend.chats.chat.attach.PreviewTopBar
import pw.komet.app.frontend.chats.chat.attach.PreviewWindow
import pw.komet.app.frontend.chats.chat.attach.clickableNoRipple
import pw.komet.app.frontend.chats.chat.attach.edit.EditorBusyOverlay
import pw.komet.app.frontend.chats.chat.attach.edit.MarkupPainter
import pw.komet.app.frontend.chats.chat.attach.edit.rememberMarkupLayout
import pw.komet.app.frontend.chats.chat.attach.previewAccent
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.LottieSlashIcon
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import kotlin.math.max

/**
 * A picked video before it is sent: a port of the original's `VideoPreviewScreen` in the
 * shared preview window — the video on a loop over the piece that is kept, with the crop,
 * colour and drawing laid over it as they will be written; the trimmer, the sound switch, the
 * four editors, and a header with the size, length and weight the send will have.
 *
 * Nothing is encoded here: the edit is kept by the sheet and the video is written once, when
 * it is sent. The editors work on a still taken where the video stands.
 *
 * Deviation: the live colour edit needs a render effect, which Android has from 12 on; below
 * that the playing video shows it only in the editors' stills and in what is sent.
 */
@Composable
fun VideoPreviewDialog(
    item: GalleryItem,
    edit: VideoEdit,
    onEditChange: (VideoEdit) -> Unit,
    origin: Rect?,
    title: String,
    ordinal: Int?,
    selectedCount: Int,
    caption: String,
    onCaptionChange: (String) -> Unit,
    onToggleSelection: (() -> Unit)?,
    onSend: () -> Unit,
    onClose: () -> Unit,
) {
    PreviewWindow(origin = origin, onClose = onClose) { close ->
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val accent = previewAccent()
        val showNotification = LocalShowNotification.current
        val frameFailed = stringResource(R.string.video_editor_frame_failed)
        val current by rememberUpdatedState(edit)
        val player = remember(item.uri) { VideoPreviewPlayer(context, item.uri) }
        val painter = rememberStillPainterForPreview()
        var info by remember { mutableStateOf<VideoInfo?>(null) }
        var sourceBytes by remember { mutableLongStateOf(0L) }
        var strip by remember { mutableStateOf<List<ImageBitmap?>>(emptyList()) }
        var editor by remember { mutableStateOf<OpenEditor?>(null) }
        var grabbing by remember { mutableStateOf(false) }

        DisposableEffect(player) { onDispose(player::release) }
        if (!grabbing && editor == null && !player.scrubbing) {
            LaunchedEffect(player, player.playing, edit.startMs, edit.endMs) {
                player.follow(edit.startMs, edit.endMs)
            }
        }
        LaunchedEffect(player.failed) { if (player.failed) showNotification(frameFailed) }
        LaunchedEffect(item.uri) {
            sourceBytes = PickedMediaStore.sizeOf(context, item.uri)
            val probed = VideoProbe.info(context, item.uri) ?: return@LaunchedEffect
            info = probed
            if (current.sourceDurationMs <= 0L) onEditChange(current.withSource(probed.durationMs))
            strip = filmstrip(context, item, probed.durationMs)
        }
        LaunchedEffect(edit.muted) { player.setMuted(edit.muted) }

        val probed = info
        val geometry = probed?.let { edit.geometry(it.width.toFloat(), it.height.toFloat()) }
        val output = geometry?.outputSize(edit.maxShortSide)
        val bytes = if (edit.hasEdits && output != null) {
            VideoSizing.estimatedBytes(output, probed.fps, edit.durationMs)
        } else {
            sourceBytes
        }

        /** The original's `_prepare`: the video stops and a still is taken where it stands. */
        fun open(kind: EditorKind) {
            if (grabbing || probed == null) return
            player.pause()
            grabbing = true
            scope.launch {
                val at = player.position.coerceIn(current.startMs, max(current.startMs, current.endMs))
                val frame = VideoProbe.frames(context, item.uri, listOf(at), STILL_SIZE, precise = true)
                    .firstOrNull()?.asImageBitmap()
                grabbing = false
                if (frame == null) showNotification(frameFailed) else editor = OpenEditor(kind, frame)
            }
        }

        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                PreviewTopBar(ordinal, accent, onToggleSelection, close) {
                    VideoHeaderTitle(
                        title = title,
                        output = output,
                        durationMs = edit.durationMs,
                        bytes = bytes,
                        modifier = Modifier.weight(1f),
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (geometry == null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(36.dp),
                            color = Color.White.copy(alpha = 0.24f),
                            strokeWidth = 2.5.dp,
                        )
                    } else {
                        VideoStage(player, geometry, edit, painter, onTap = { player.togglePlay(current) })
                    }
                }
                Column(
                    Modifier
                        .safeBarsPadding(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                        .imePadding()
                        .padding(start = BAR_INSET, end = BAR_INSET, bottom = 8.dp),
                ) {
                    Row {
                        Box(
                            Modifier.size(48.dp).clickableNoRipple { onEditChange(current.copy(muted = !current.muted)) },
                            contentAlignment = Alignment.Center,
                        ) {
                            LottieSlashIcon(
                                asset = VOLUME_ICON,
                                slashed = edit.muted,
                                color = if (edit.muted) accent else Color.White,
                                size = 26.dp,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    if (probed != null && edit.sourceDurationMs > 0L) {
                        TrimBar(
                            frames = strip,
                            durationMs = edit.sourceDurationMs,
                            startMs = edit.startMs,
                            endMs = edit.endMs,
                            accent = accent,
                            position = { player.position },
                            onScrub = player::scrub,
                            onTrim = { start, end, active ->
                                if (active) onEditChange(current.copy(startMs = start, endMs = end))
                            },
                            modifier = Modifier.padding(horizontal = trimInset()),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (onToggleSelection != null) PreviewCaptionField(
                        caption = caption,
                        hint = stringResource(R.string.video_editor_caption_hint),
                        onChange = onCaptionChange,
                        count = selectedCount,
                    )
                    Spacer(Modifier.height(10.dp))
                    PreviewToolbar(accent = accent, onSend = onSend,
                        actionIcon = if (onToggleSelection == null) Symbols.check else Symbols.send) {
                        PreviewTool(Symbols.crop_rotate, onTap = { open(EditorKind.Crop) })
                        PreviewTool(Symbols.brush, onTap = { open(EditorKind.Draw) })
                        QualityBadge(
                            shortSide = edit.maxShortSide ?: geometry?.naturalShortSide ?: 0,
                            onTap = { open(EditorKind.Quality) },
                        )
                        PreviewTool(Symbols.tune, onTap = { open(EditorKind.Adjust) })
                    }
                }
            }
            if (grabbing) EditorBusyOverlay()
        }

        val opened = editor
        if (opened != null && geometry != null && probed != null) {
            val dismiss = { editor = null }
            fun apply(change: (VideoEdit) -> VideoEdit) {
                editor = null
                onEditChange(change(current))
            }
            when (opened.kind) {
                EditorKind.Crop -> VideoCropDialog(
                    frame = opened.frame,
                    adjust = edit.adjust,
                    initial = edit.crop,
                    accent = accent,
                    onDone = { crop -> apply { it.copy(crop = crop) } },
                    onClose = dismiss,
                )
                EditorKind.Draw -> VideoDrawDialog(
                    frame = opened.frame,
                    geometry = geometry,
                    adjust = edit.adjust,
                    initialMarks = edit.marks,
                    accent = accent,
                    onDone = { marks, canvas -> apply { it.copy(marks = marks, marksCanvas = canvas) } },
                    onClose = dismiss,
                )
                EditorKind.Adjust -> VideoAdjustDialog(
                    frame = opened.frame,
                    geometry = geometry,
                    initial = edit.adjust,
                    marks = edit.marks,
                    marksCanvas = edit.marksCanvas,
                    accent = accent,
                    onDone = { adjust -> apply { it.copy(adjust = adjust) } },
                    onClose = dismiss,
                )
                EditorKind.Quality -> VideoQualityDialog(
                    frame = opened.frame,
                    geometry = geometry,
                    adjust = edit.adjust,
                    marks = edit.marks,
                    marksCanvas = edit.marksCanvas,
                    selected = edit.maxShortSide ?: geometry.naturalShortSide,
                    fps = probed.fps,
                    durationMs = edit.durationMs,
                    title = title,
                    accent = accent,
                    onDone = { side ->
                        apply { it.copy(maxShortSide = side.takeIf { value -> value < geometry.naturalShortSide }) }
                    },
                    onClose = dismiss,
                )
            }
        }
    }
}

private enum class EditorKind { Crop, Draw, Adjust, Quality }

private class OpenEditor(val kind: EditorKind, val frame: ImageBitmap)

/**
 * The playing video at the shape it comes out in. The picture goes to a TextureView, whose
 * content can be placed by a matrix and clipped — a SurfaceView ignores both — and the colour,
 * vignette and drawing are laid over it as the export will lay them.
 */
@Composable
private fun VideoStage(
    player: VideoPreviewPlayer,
    geometry: VideoGeometry,
    edit: VideoEdit,
    painter: MarkupPainter,
    onTap: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val aspect = if (geometry.naturalHeight > 0f) geometry.naturalWidth / geometry.naturalHeight else 1f
        val width = if (maxWidth / maxHeight > aspect) maxHeight * aspect else maxWidth
        val height = width / aspect
        val density = LocalDensity.current
        val viewWidth = with(density) { width.toPx() }
        val viewHeight = with(density) { height.toPx() }
        Box(
            Modifier
                .size(width, height)
                .clipToBounds()
                .clickableNoRipple(onTap),
            contentAlignment = Alignment.Center,
        ) {
            var view by remember { mutableStateOf<TextureView?>(null) }
            AndroidView(
                factory = { TextureView(it).also { created -> view = created } },
                update = { it.setTransform(geometry.textureMatrix(viewWidth, viewHeight)) },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { renderEffect = edit.adjust.liveEffect() },
            )
            DisposableEffect(view) {
                val attached = view
                attached?.let(player::attach)
                onDispose { attached?.let(player::detach) }
            }
            Canvas(Modifier.fillMaxSize()) {
                drawVideoOverlay(edit.adjust, edit.marks, edit.marksCanvas, painter)
            }
            if (!player.playing) PlayBadge()
        }
    }
}

private fun ColorAdjust.liveEffect(): androidx.compose.ui.graphics.RenderEffect? {
    if (colorPristine || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    return RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix())).asComposeRenderEffect()
}

@Composable
private fun rememberStillPainterForPreview(): MarkupPainter {
    val layout = rememberMarkupLayout()
    return remember(layout) { MarkupPainter(layout) }
}

@Composable
private fun PlayBadge() {
    Box(
        Modifier.size(62.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        SymbolIcon(Symbols.play_arrow, color = Color.White, size = 34.dp, fill = true)
    }
}

/** The original's `_QualityBadge`: the short side over the HD glyph. */
@Composable
private fun QualityBadge(shortSide: Int, onTap: () -> Unit) {
    Box(Modifier.size(52.dp).clickableNoRipple(onTap), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$shortSide",
                color = Color.White,
                fontSize = 9.sp,
                lineHeight = 9.sp,
                fontWeight = FontWeight.W700,
            )
            SymbolIcon(Symbols.hd, color = Color.White, size = 22.dp, fill = true)
        }
    }
}

/**
 * The trimmer's handles sit at its ends, so the bar keeps clear of the system's back-gesture
 * edges or its ends could not be caught — the original's `_trimMinInset`.
 */
@Composable
private fun trimInset() = with(LocalDensity.current) {
    val gestures = WindowInsets.systemGestures
    val direction = LocalLayoutDirection.current
    val edge = max(gestures.getLeft(this, direction), gestures.getRight(this, direction))
    maxOf(TRIM_MIN_INSET, edge.toDp() + 8.dp - BAR_INSET)
}

private suspend fun filmstrip(context: Context, item: GalleryItem, durationMs: Long): List<ImageBitmap?> {
    if (durationMs <= 0L) return emptyList()
    val step = durationMs.toDouble() / STRIP_FRAMES
    val times = List(STRIP_FRAMES) { index -> (step * (index + 0.5)).toLong() }
    return VideoProbe.frames(context, item.uri, times, STRIP_FRAME_SIZE).map { it?.asImageBitmap() }
}

private val BAR_INSET = 8.dp
private val TRIM_MIN_INSET = 16.dp
private const val STRIP_FRAMES = 12
private const val STRIP_FRAME_SIZE = 160
private const val STILL_SIZE = 1280
private const val VOLUME_ICON = "lottie/ic_volume_on_to_off.json"
