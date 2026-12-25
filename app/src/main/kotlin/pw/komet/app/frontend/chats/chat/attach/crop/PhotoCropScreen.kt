package pw.komet.app.frontend.chats.chat.attach.crop

import pw.komet.app.frontend.widgets.TraceOverlay
import pw.komet.app.frontend.widgets.safeBarsPadding
import pw.komet.app.frontend.lock.fillScreen
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pw.komet.app.R
import pw.komet.app.data.media.crop.CropHandle
import pw.komet.app.data.media.crop.CropState
import pw.komet.app.data.media.crop.PhotoCropBaker
import pw.komet.app.frontend.chats.chat.attach.clickableNoRipple
import pw.komet.app.frontend.widgets.LocalShowNotification
import java.io.File

/**
 * The crop, straighten, rotate and flip editor: a port of the original's `PhotoCropEditor`
 * over its `CropWorkspace`.
 *
 * The picture is drawn under a frame that never leaves it, and the scene zooms to whatever
 * the frame holds after every drag, as the original does. What the editor keeps is the
 * [CropState] — turns, flip, angle and the frame as a fraction of the viewport — so re-opening
 * it puts the frame back where it was and the crop is always baked from the SOURCE, never
 * from an already cropped copy.
 */
@Composable
fun PhotoCropDialog(
    source: Uri,
    initial: CropState?,
    accent: Color,
    onDone: (File, CropState) -> Unit,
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
        TraceOverlay("Crop")
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { dialogWindow?.let { fillScreen(it, light = false) } }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val showNotification = LocalShowNotification.current
        val applyFailed = stringResource(R.string.photo_editor_apply_failed)
        var image by remember(source) { mutableStateOf<ImageBitmap?>(null) }
        var busy by remember { mutableStateOf(false) }

        LaunchedEffect(source) {
            image = withContext(Dispatchers.IO) {
                PhotoCropBaker.decodeOriented(context, source, DISPLAY_MAX)?.asImageBitmap()
            }
            if (image == null) onClose()
        }
        BackHandler { if (!busy) onClose() }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val picture = image
            if (picture == null) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(36.dp),
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                )
            } else {
                CropWorkspace(
                    image = picture,
                    initial = initial,
                    accent = accent,
                    busy = busy,
                    onCancel = onClose,
                    onApply = { state, viewport, changed, _ ->
                        if (!changed) {
                            onClose()
                            return@CropWorkspace
                        }
                        busy = true
                        scope.launch {
                            val file = PhotoCropBaker.bake(context, source, state, viewport.width, viewport.height)
                            busy = false
                            if (file == null) showNotification(applyFailed) else onDone(file, state)
                        }
                    },
                )
            }
            if (busy) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center).size(36.dp),
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                    )
                }
            }
        }
    }
}

/**
 * The frame, the tools and the actions over any still: the photo editor bakes what DONE
 * reports, the video editor keeps it as an instruction. [colorFilter] lets a video's colour
 * edit show under the frame. DONE reports whether anything changed against what the editor
 * was opened with, and whether the result is the untouched picture.
 */
@Composable
internal fun CropWorkspace(
    image: ImageBitmap,
    initial: CropState?,
    accent: Color,
    busy: Boolean,
    onCancel: () -> Unit,
    onApply: (state: CropState, viewport: Size, changed: Boolean, identity: Boolean) -> Unit,
    colorFilter: ColorFilter? = null,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val state = remember(image, density) {
        CropWorkspaceState(
            imageWidth = image.width.toFloat(),
            imageHeight = image.height.toFloat(),
            initial = initial,
            scope = scope,
            density = density,
        )
    }

    Column(Modifier.fillMaxSize().safeBarsPadding()) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged { measured ->
                    state.layout(Size(measured.width.toFloat(), measured.height.toFloat()))
                }
                .pointerInput(state) {
                    var handle = CropHandle.NONE
                    detectDragGestures(
                        onDragStart = { position -> handle = state.grab(position.x, position.y) },
                        onDragEnd = {
                            state.release(handle)
                            handle = CropHandle.NONE
                        },
                        onDragCancel = {
                            state.release(handle)
                            handle = CropHandle.NONE
                        },
                    ) { change, dragged ->
                        if (handle == CropHandle.NONE) return@detectDragGestures
                        change.consume()
                        state.drag(handle, dragged.x, dragged.y)
                    }
                },
        ) {
            val frame = state.crop
            if (frame != null) {
                Canvas(Modifier.fillMaxSize()) {
                    val view = state.liveView
                    drawPicture(
                        image,
                        colorFilter,
                        view.pictureMatrix(
                            geometry = state.geometry,
                            crop = frame,
                            viewport = size,
                            imageWidth = image.width.toFloat(),
                            imageHeight = image.height.toFloat(),
                        ),
                    )
                    drawCropChrome(view.rect(frame, size))
                }
            }
        }
        CropTools(
            straightenDeg = state.straightenDeg,
            flipped = state.flipH,
            accent = accent,
            onStraighten = { state.straightenDeg = it },
            onFlip = state::flip,
            onRotate = state::rotate,
        )
        CropActions(
            accent = accent,
            busy = busy,
            onCancel = onCancel,
            onReset = state::reset,
            onDone = {
                val result = state.result()
                if (result == null) {
                    onCancel()
                } else {
                    onApply(result, state.viewport, state.changes(result), state.isIdentity())
                }
            },
        )
    }
}

private fun DrawScope.drawPicture(image: ImageBitmap, colorFilter: ColorFilter?, matrix: Matrix) {
    drawIntoCanvas { canvas ->
        canvas.save()
        canvas.concat(matrix)
        canvas.drawImage(
            image,
            Offset.Zero,
            Paint().apply {
                filterQuality = FilterQuality.Medium
                this.colorFilter = colorFilter
            },
        )
        canvas.restore()
    }
}

private const val DISPLAY_MAX = 2048
