package pw.komet.app.frontend.chats.chat.attach.edit

import pw.komet.app.frontend.widgets.TraceOverlay
import pw.komet.app.frontend.lock.fillScreen
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotateRad
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.data.media.crop.PhotoCropBaker
import pw.komet.app.data.media.edit.PhotoMarkupBaker
import pw.komet.app.frontend.widgets.LocalShowNotification
import java.io.File
import kotlin.math.roundToInt

/**
 * The draw editor: a port of the original's `PhotoDrawEditor` over its `MarkupEditor`.
 *
 * Marks are kept in dp over the box the picture is shown in, and the bake only scales the
 * canvas before painting them again through the same [MarkupPainter] — so a stroke lands on
 * the photo exactly where the finger left it, whatever the photo's own resolution. Text is laid
 * out at a density of one for the same reason: its size is a length in that space, not a
 * pixel count. The stickers tab is the original's own disabled one.
 */
@Composable
fun PhotoMarkupDialog(
    source: Uri,
    accent: Color,
    onDone: (File) -> Unit,
    initialTab: EditTab = EditTab.Draw,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            dismissOnBackPress = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        TraceOverlay("Markup")
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { dialogWindow?.let { fillScreen(it, light = false) } }
        val context = LocalContext.current
        var image by remember(source) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(source) {
            image = withContext(Dispatchers.IO) {
                PhotoCropBaker.decodeOriented(context, source, DISPLAY_MAX)?.asImageBitmap()
            }
            if (image == null) onClose()
        }
        val scope = rememberCoroutineScope()
        val showNotification = LocalShowNotification.current
        val applyFailed = stringResource(R.string.photo_editor_apply_changes_failed)
        var baking by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val picture = image
            if (picture == null) {
                EditorSpinner(Modifier.align(Alignment.Center))
            } else {
                MarkupWorkspace(
                    aspect = picture.width.toFloat() / picture.height.toFloat(),
                    initialMarks = emptyList(),
                    accent = accent,
                    busy = baking,
                    initialTab = initialTab,
                    drawBackground = {
                        drawImage(
                            image = picture,
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            filterQuality = FilterQuality.Medium,
                        )
                    },
                    onClose = onClose,
                    onApply = { result ->
                        if (result.marks.isEmpty()) {
                            onClose()
                            return@MarkupWorkspace
                        }
                        baking = true
                        scope.launch {
                            val file = PhotoMarkupBaker.bake(
                                context,
                                source,
                                result.canvas.width,
                                result.canvas.height,
                            ) { canvas -> result.painter.paint(canvas, result.canvas, result.marks) }
                            baking = false
                            if (file == null) showNotification(applyFailed) else onDone(file)
                        }
                    },
                )
            }
        }
    }
}

/**
 * What DONE hands back: the marks, the dp box they were drawn in, and a painter whose text
 * layouts are already taken, so the marks can be painted off the main thread.
 */
class MarkupResult internal constructor(
    val marks: List<EditMark>,
    val canvas: Size,
    internal val painter: MarkupPainter,
)

/**
 * The draw editor over any picture, the original's `MarkupEditor`: the photo editor bakes what
 * DONE hands back, the video editor keeps it. [drawBackground] paints the picture into the box
 * of ratio [aspect] the marks are drawn in.
 */
@Composable
internal fun MarkupWorkspace(
    aspect: Float,
    initialMarks: List<EditMark>,
    accent: Color,
    busy: Boolean,
    drawBackground: DrawScope.() -> Unit,
    onClose: () -> Unit,
    onApply: (MarkupResult) -> Unit,
    initialTab: EditTab = EditTab.Draw,
) {
    val layoutOf = rememberMarkupLayout()
    val painter = remember(layoutOf) { MarkupPainter(layoutOf) }
    val state = remember(layoutOf, initialTab) {
        MarkupEditorState(initialMarks) { textMarkBox(layoutOf(it).sizeFloat()) }.also { it.openTab(initialTab) }
    }
    var asking by remember { mutableStateOf(initialTab == EditTab.Text) }

    BackHandler { if (!busy) onClose() }

    fun apply() {
        if (busy) return
        val marks = state.marks
        val layouts = marks.filterIsInstance<TextMark>().associate { it.id to layoutOf(it) }
        onApply(MarkupResult(marks, state.canvasSize, MarkupPainter { layouts.getValue(it.id) }))
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            MarkupTopBar(
                hasMarks = state.marks.isNotEmpty(),
                onUndo = state::undo,
                onClearAll = state::clearAll,
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val ratio = if (aspect > 0f) aspect else 1f
                val boxWidth = if (maxWidth / maxHeight > ratio) maxHeight * ratio else maxWidth
                val boxHeight = boxWidth / ratio
                state.canvasSize = Size(boxWidth.value, boxHeight.value)
                Canvas(
                    Modifier
                        .align(Alignment.Center)
                        .size(boxWidth, boxHeight)
                        .clipToBounds()
                        .pointerInput(state) {
                            detectDragGestures(
                                onDragStart = { state.press(logical(it)) },
                                onDragEnd = state::lift,
                                onDragCancel = state::lift,
                            ) { change, _ ->
                                change.consume()
                                state.move(logical(change.position))
                            }
                        },
                ) {
                    drawBackground()
                    val logicalSize = Size(size.width / density, size.height / density)
                    val marks = state.marks
                    val live = state.live
                    val selected = state.selectedText
                    scale(density, pivot = Offset.Zero) {
                        drawIntoCanvas { painter.paint(it, logicalSize, marks, live) }
                        if (selected != null) {
                            drawTextSelection(selected, textMarkBox(layoutOf(selected).sizeFloat()), accent)
                        }
                    }
                }
            }
            MarkupBottomPanel(
                tab = state.tab,
                tool = state.tool,
                color = state.color,
                shape = state.shape,
                paletteOpen = state.paletteOpen,
                shapesOpen = state.shapesOpen,
                onColor = state::pickColor,
                onTogglePalette = state::togglePalette,
                onToggleShapes = state::toggleShapes,
                onTool = state::pickTool,
                onShape = state::pickShape,
                onAddText = { asking = true },
                onTab = state::openTab,
                onClose = onClose,
                onApply = ::apply,
            )
        }
        if (state.tab == EditTab.Draw) {
            StrokeWidthSlider(
                width = state.strokeWidth,
                onChange = { state.strokeWidth = it },
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 2.dp),
            )
        }
        if (busy) EditorBusyOverlay()
    }
    if (asking) {
        TextMarkDialog(
            multiline = initialTab == EditTab.Text,
            onDismiss = { asking = false },
            onConfirm = { text ->
                asking = false
                state.addText(text)
            },
        )
    }
}

/** Text marks laid out at a density of one, the space marks are kept in. */
@Composable
internal fun rememberMarkupLayout(): (TextMark) -> TextLayoutResult {
    val fontResolver = LocalFontFamilyResolver.current
    val measurer = remember(fontResolver) { TextMeasurer(fontResolver, Density(1f), LayoutDirection.Ltr) }
    return remember(measurer) { { mark: TextMark -> measureMarkupText(measurer, mark) } }
}

/** The original's `BusyOverlay`: the editor dimmed under a spinner while it works. */
@Composable
internal fun EditorBusyOverlay() {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.54f))) {
        EditorSpinner(Modifier.align(Alignment.Center).size(44.dp))
    }
}

@Composable
internal fun EditorSpinner(modifier: Modifier = Modifier) {
    CircularProgressIndicator(
        modifier = modifier.size(36.dp),
        color = Color.White,
        strokeWidth = 2.5.dp,
    )
}

private fun PointerInputScope.logical(position: Offset): Offset =
    Offset(position.x / density, position.y / density)

private fun TextLayoutResult.sizeFloat(): Size = Size(size.width.toFloat(), size.height.toFloat())

/** A text mark laid out as the editor shows it; the measurer must be at a density of one. */
internal fun measureMarkupText(measurer: TextMeasurer, mark: TextMark): TextLayoutResult =
    measurer.measure(
        text = mark.text,
        style = TextStyle(
            color = mark.color,
            fontSize = mark.fontSize.sp,
            fontWeight = FontWeight.W600,
            textAlign = TextAlign.Center,
            shadow = Shadow(color = Color.Black.copy(alpha = 0.54f), blurRadius = 4f),
        ),
        constraints = Constraints(maxWidth = TEXT_MAX_WIDTH),
    )

/** The dashed frame round the selected text and its two grips, the original's `SelectionPainter`. */
private fun DrawScope.drawTextSelection(mark: TextMark, box: Size, accent: Color) {
    translate(mark.position.x, mark.position.y) {
        rotateRad(mark.rotation, pivot = Offset.Zero) {
            val halfWidth = box.width / 2f
            val halfHeight = box.height / 2f
            drawRect(
                color = Color.White,
                topLeft = Offset(-halfWidth, -halfHeight),
                size = box,
                style = Stroke(width = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 5f))),
            )
            listOf(Offset(-halfWidth, 0f), Offset(halfWidth, 0f)).forEach { grip ->
                drawCircle(accent, radius = 7f, center = grip)
                drawCircle(Color.White, radius = 7f, center = grip, style = Stroke(width = 2f))
            }
        }
    }
}

private const val DISPLAY_MAX = 2048
private const val TEXT_MAX_WIDTH = 2000
