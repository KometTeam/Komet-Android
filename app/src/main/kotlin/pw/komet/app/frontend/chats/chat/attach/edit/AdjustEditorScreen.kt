package pw.komet.app.frontend.chats.chat.attach.edit

import pw.komet.app.frontend.widgets.TraceOverlay
import pw.komet.app.frontend.widgets.safeBarsPadding
import pw.komet.app.frontend.lock.fillScreen
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.data.media.crop.PhotoCropBaker
import pw.komet.app.data.media.edit.BlurMask
import pw.komet.app.data.media.edit.BlurMode
import pw.komet.app.data.media.edit.ColorAdjust
import pw.komet.app.data.media.edit.PhotoAdjustBaker
import pw.komet.app.data.media.edit.PhotoBlur
import pw.komet.app.data.media.edit.ToneCurves
import pw.komet.app.frontend.widgets.LocalShowNotification
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The adjust editor: a port of the original's `PhotoAdjustEditor` — sliders, a radial or
 * linear blur and tone curves.
 *
 * Curves are previewed over a copy 480 pixels wide, as the original does, since a lookup over
 * the whole picture on every drag would stall the finger; the bake applies the same tables to
 * the full photo. The preview blur is the original's 16 dp, the bake's a fiftieth of the width.
 */
@Composable
fun PhotoAdjustDialog(
    source: Uri,
    accent: Color,
    onDone: (File) -> Unit,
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
        TraceOverlay("PhotoAdjust")
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { dialogWindow?.let { fillScreen(it, light = false) } }
        val context = LocalContext.current
        var picture by remember(source) { mutableStateOf<AdjustPicture?>(null) }
        LaunchedEffect(source) {
            picture = withContext(Dispatchers.IO) { loadPicture(context, source) }
            if (picture == null) onClose()
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val loaded = picture
            if (loaded == null) {
                EditorSpinner(Modifier.align(Alignment.Center))
            } else {
                AdjustEditor(source, loaded, accent, onDone, onClose)
            }
        }
    }
}

/** The photo as shown, and the small copy the curves are previewed on. */
private class AdjustPicture(val image: ImageBitmap, val small: IntArray, val smallWidth: Int, val smallHeight: Int)

@Composable
private fun AdjustEditor(
    source: Uri,
    picture: AdjustPicture,
    accent: Color,
    onDone: (File) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val showNotification = LocalShowNotification.current
    val applyFailed = stringResource(R.string.photo_editor_apply_failed)
    val state = remember { AdjustEditorState() }
    var curved by remember { mutableStateOf<ImageBitmap?>(null) }
    var blurred by remember { mutableStateOf<ImageBitmap?>(null) }
    var baking by remember { mutableStateOf(false) }

    val curves = state.curves
    LaunchedEffect(curves) {
        curved = if (curves.identity) null else withContext(Dispatchers.Default) { curvedCopy(picture, curves) }
    }
    val shown = curved ?: picture.image
    val blurring = state.mask.enabled

    BackHandler { if (!baking) onClose() }

    fun done() {
        if (baking) return
        if (state.pristine) {
            onClose()
            return
        }
        baking = true
        scope.launch {
            val file = PhotoAdjustBaker.bake(context, source, state.adjust, state.mask, state.curves)
            baking = false
            if (file == null) showNotification(applyFailed) else onDone(file)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeBarsPadding()) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                val aspect = picture.image.width.toFloat() / picture.image.height.toFloat()
                val rectWidth = if (maxWidth / maxHeight > aspect) maxHeight * aspect else maxWidth
                val rectHeight = rectWidth / aspect
                val shownWidth = rectWidth.value * density
                LaunchedEffect(shown, blurring, shownWidth) {
                    if (!blurring || shownWidth <= 0f) {
                        blurred = null
                        return@LaunchedEffect
                    }
                    val sigma = PREVIEW_BLUR_DP * density * shown.width / shownWidth
                    blurred = withContext(Dispatchers.Default) {
                        PhotoBlur.blurredCopy(shown.asAndroidBitmap(), sigma)?.asImageBitmap()
                    }
                }
                Canvas(
                    Modifier
                        .align(Alignment.Center)
                        .size(rectWidth, rectHeight)
                        .then(previewGestures(state)),
                ) {
                    drawAdjusted(shown, blurred, state.adjust, state.mask)
                    val area = Size(size.width / density, size.height / density)
                    scale(density, pivot = Offset.Zero) {
                        when (state.tab) {
                            AdjustTab.Blur -> if (state.mask.enabled) drawBlurGuides(state.mask, area)
                            AdjustTab.Curves -> drawCurve(
                                state.curves[state.channel].points,
                                channelColor(state.channel),
                                area,
                            )
                            AdjustTab.Adjust -> Unit
                        }
                    }
                }
            }
            when (state.tab) {
                AdjustTab.Adjust -> AdjustSliders(state.adjust) { state.adjust = it }
                AdjustTab.Blur -> BlurOptions(state.mask.mode, accent, state::pickBlur)
                AdjustTab.Curves -> ChannelOptions(state.channel, state::pickChannel)
            }
            AdjustBottomBar(
                tab = state.tab,
                accent = accent,
                busy = baking,
                onCancel = onClose,
                onTab = state::openTab,
                onDone = ::done,
            )
        }
        if (baking) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.54f))) {
                EditorSpinner(Modifier.align(Alignment.Center).size(44.dp))
            }
        }
    }
}

/** Only the blur and curves tabs take gestures on the picture, and each its own. */
private fun previewGestures(state: AdjustEditorState): Modifier = when (state.tab) {
    AdjustTab.Adjust -> Modifier
    AdjustTab.Blur -> if (!state.mask.enabled) {
        Modifier
    } else {
        Modifier.pointerInput(state, AdjustTab.Blur) {
            detectDragGestures(onDragStart = { state.pressBlur(logical(it), logicalArea()) }) { change, dragged ->
                change.consume()
                state.dragBlur(logical(change.position), logical(dragged), logicalArea())
            }
        }
    }
    AdjustTab.Curves -> Modifier
        .pointerInput(state, AdjustTab.Curves) {
            detectDragGestures(
                onDragStart = { state.pressCurve(logical(it), logicalArea()) },
                onDragEnd = state::liftCurve,
                onDragCancel = state::liftCurve,
            ) { change, _ ->
                change.consume()
                state.dragCurve(logical(change.position), logicalArea())
            }
        }
        .pointerInput(state, "remove") {
            detectTapGestures(onDoubleTap = { state.removeCurvePoint(logical(it), logicalArea()) })
        }
}

/**
 * The picture as it will be baked: colour matrix over everything, the blurred copy under the
 * sharp one where the mask lets it through, the vignette on top.
 */
private fun DrawScope.drawAdjusted(shown: ImageBitmap, blurred: ImageBitmap?, adjust: ColorAdjust, mask: BlurMask) {
    val filter = if (adjust.colorPristine) null else ColorFilter.colorMatrix(ColorMatrix(adjust.matrix()))
    val target = IntSize(size.width.roundToInt(), size.height.roundToInt())
    if (mask.enabled && blurred != null) {
        drawImage(blurred, dstSize = target, colorFilter = filter, filterQuality = FilterQuality.Medium)
        drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), Paint()) }
        drawImage(shown, dstSize = target, colorFilter = filter, filterQuality = FilterQuality.Medium)
        drawRect(brush = sharpMask(mask), blendMode = BlendMode.DstIn)
        drawIntoCanvas { it.restore() }
    } else {
        drawImage(shown, dstSize = target, colorFilter = filter, filterQuality = FilterQuality.Medium)
    }
    if (adjust.vignette > 0f) {
        drawRect(
            brush = Brush.radialGradient(
                ColorAdjust.VIGNETTE_START to Color.Transparent,
                1f to Color.Black.copy(alpha = adjust.vignetteAlpha),
                center = Offset(size.width / 2f, size.height / 2f),
                radius = ColorAdjust.VIGNETTE_RADIUS * min(size.width, size.height),
            ),
        )
    }
}

private fun DrawScope.sharpMask(mask: BlurMask): Brush =
    if (mask.mode == BlurMode.Radial) {
        Brush.radialGradient(
            0f to Color.White,
            mask.radialInnerStop() to Color.White,
            1f to Color.Transparent,
            center = Offset(mask.centerX * size.width, mask.centerY * size.height),
            radius = (mask.outer * min(size.width, size.height)).coerceAtLeast(1f),
        )
    } else {
        val stops = mask.linearStops()
        Brush.verticalGradient(
            stops[0] to Color.Transparent,
            stops[1] to Color.White,
            stops[2] to Color.White,
            stops[3] to Color.Transparent,
            startY = 0f,
            endY = size.height,
        )
    }

private fun PointerInputScope.logical(position: Offset): Offset =
    Offset(position.x / density, position.y / density)

private fun PointerInputScope.logicalArea(): Size =
    Size(size.width / density, size.height / density)

private fun loadPicture(context: android.content.Context, source: Uri): AdjustPicture? {
    val display = PhotoCropBaker.decodeOriented(context, source, DISPLAY_MAX) ?: return null
    val width = SMALL_WIDTH
    val height = (display.height * SMALL_WIDTH / display.width.toFloat()).roundToInt().coerceAtLeast(1)
    val small = runCatching { Bitmap.createScaledBitmap(display, width, height, true) }.getOrNull() ?: return null
    val pixels = IntArray(width * height)
    small.getPixels(pixels, 0, width, 0, 0, width, height)
    if (small !== display) small.recycle()
    return AdjustPicture(display.asImageBitmap(), pixels, width, height)
}

private fun curvedCopy(picture: AdjustPicture, curves: ToneCurves): ImageBitmap {
    val pixels = picture.small.copyOf()
    curves.tables().applyTo(pixels)
    return Bitmap.createBitmap(pixels, picture.smallWidth, picture.smallHeight, Bitmap.Config.ARGB_8888)
        .asImageBitmap()
}

private const val DISPLAY_MAX = 2048
private const val SMALL_WIDTH = 480
private const val PREVIEW_BLUR_DP = 16f
