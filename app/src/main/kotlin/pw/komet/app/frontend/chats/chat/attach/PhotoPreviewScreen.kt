package pw.komet.app.frontend.chats.chat.attach

import androidx.compose.foundation.layout.WindowInsetsSides
import pw.komet.app.frontend.widgets.safeBarsPadding
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import pw.komet.app.R
import pw.komet.app.data.media.GalleryImageLoader
import pw.komet.app.data.media.GalleryItem
import pw.komet.app.data.media.crop.CropState
import pw.komet.app.frontend.chats.chat.attach.crop.PhotoCropDialog
import pw.komet.app.frontend.chats.chat.attach.edit.PhotoAdjustDialog
import pw.komet.app.frontend.chats.chat.attach.edit.PhotoMarkupDialog
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import java.io.File

/**
 * The picked photo before it is sent: a port of the original's `MediaPreviewScreen`, in the
 * shared [PreviewWindow].
 *
 * Crop, draw and adjust open their editors over this window; what they write replaces the
 * photo here at once, as the original's `_applyCrop`/`_applyBaked` do.
 *
 * Deviation: the original's file toggle (`PreviewFileToggle`) only changes its own colour and
 * is read by nothing. Here it does what it shows — while it is on, the send hands the
 * selection over as documents. Like the original's it lives only as long as this screen.
 */
@Composable
fun PhotoPreviewDialog(
    item: GalleryItem,
    cropSource: Uri,
    cropState: CropState?,
    origin: Rect?,
    title: String,
    ordinal: Int?,
    selectedCount: Int,
    caption: String,
    onCaptionChange: (String) -> Unit,
    onToggleSelection: () -> Unit,
    onCropApplied: (File, CropState) -> Unit,
    onBaked: (File) -> Unit,
    onSend: (asFiles: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    PreviewWindow(origin = origin, onClose = onClose) { close ->
        var cropping by remember { mutableStateOf(false) }
        var drawing by remember { mutableStateOf(false) }
        var adjusting by remember { mutableStateOf(false) }
        var asFiles by remember { mutableStateOf(false) }
        val accent = previewAccent()

        Column(Modifier.fillMaxSize()) {
            PreviewTopBar(ordinal, accent, onToggleSelection, close) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    lineHeight = 21.6.sp,
                    fontWeight = FontWeight.W500,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            ZoomableImage(item, Modifier.weight(1f).fillMaxWidth())
            Column(
                Modifier
                    .safeBarsPadding(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    .imePadding()
                    .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            ) {
                PreviewCaptionField(
                    caption = caption,
                    hint = stringResource(R.string.attach_sheet_add_caption_hint),
                    onChange = onCaptionChange,
                    count = selectedCount,
                )
                Spacer(Modifier.height(10.dp))
                PreviewToolbar(accent = accent, onSend = { onSend(asFiles) }) {
                    PreviewTool(Symbols.crop_rotate, onTap = { cropping = true })
                    PreviewTool(Symbols.brush, onTap = { drawing = true })
                    FileToggle(asFiles, accent) { asFiles = !asFiles }
                    PreviewTool(Symbols.tune, onTap = { adjusting = true })
                }
            }
        }
        if (cropping) {
            PhotoCropDialog(
                source = cropSource,
                initial = cropState,
                accent = accent,
                onDone = { file, state ->
                    cropping = false
                    onCropApplied(file, state)
                },
                onClose = { cropping = false },
            )
        }
        if (drawing) {
            PhotoMarkupDialog(
                source = item.uri,
                accent = accent,
                onDone = { file ->
                    drawing = false
                    onBaked(file)
                },
                onClose = { drawing = false },
            )
        }
        if (adjusting) {
            PhotoAdjustDialog(
                source = item.uri,
                accent = accent,
                onDone = { file ->
                    adjusting = false
                    onBaked(file)
                },
                onClose = { adjusting = false },
            )
        }
    }
}

@Composable
private fun ZoomableImage(item: GalleryItem, modifier: Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = modifier.pointerInput(item.id) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 4f)
                offset = if (scale > 1f) offset + pan else Offset.Zero
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = item.uri,
            imageLoader = GalleryImageLoader.get(LocalContext.current),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

/** The original's `PreviewFileToggle`: dim at rest, a light tint of the accent while on. */
@Composable
private fun FileToggle(active: Boolean, accent: Color, onToggle: () -> Unit) {
    val color by animateColorAsState(
        targetValue = if (active) lerp(Color.White, accent, 0.4f) else Color.White.copy(alpha = 0.54f),
        animationSpec = tween(160, easing = EaseOut),
        label = "fileToggle",
    )
    Box(Modifier.size(52.dp).clickableNoRipple(onToggle), contentAlignment = Alignment.Center) {
        SymbolIcon(Symbols.description, color = color, size = 24.dp)
    }
}
