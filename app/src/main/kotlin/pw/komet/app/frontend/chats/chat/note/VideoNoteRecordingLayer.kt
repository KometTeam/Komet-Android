package pw.komet.app.frontend.chats.chat.note

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import pw.komet.app.data.media.note.VideoNoteRecorder
import pw.komet.app.frontend.widgets.KometPill
import pw.komet.app.frontend.widgets.LottieSlashIcon
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

/**
 * How far the recording layer is shown, 0..1: the original runs a 260 ms controller both ways
 * and reads it through `Curves.easeOut`, which is what is kept here — easing on the value, so
 * the way back mirrors the way in.
 */
@Composable
fun rememberNoteReveal(recording: Boolean): Float {
    val linear by animateFloatAsState(
        targetValue = if (recording) 1f else 0f,
        animationSpec = tween(REVEAL_MILLIS, easing = LinearEasing),
        label = "noteReveal",
    )
    return EaseOut.transform(linear)
}

/**
 * The chat behind a note being recorded, blurred as the original's `BackdropFilter` blurs it:
 * sigma 18 at full reveal. Android takes a radius, and turns it into sigma as 0.577·r + 0.5.
 */
fun Modifier.noteBackdrop(reveal: Float): Modifier {
    val sigma = OVERLAY_SIGMA * reveal
    if (sigma <= 0.5f) return this
    return blur(((sigma - 0.5f) / 0.57735f).dp)
}

/**
 * The original's `VideoNoteRecordingLayer`, laid over the message list while a note records:
 * a 35% black veil that takes every tap, the 260 dp preview circle with the minute running
 * round it in white, and the flip and torch buttons at the bottom left, 12 dp above the
 * composer.
 */
@Composable
fun BoxScope.VideoNoteRecordingLayer(controller: VideoNoteController, reveal: Float) {
    if (reveal <= 0.001f) return
    Box(
        Modifier
            .matchParentSize()
            .background(Color.Black.copy(alpha = 0.35f * reveal))
            .pointerInput(Unit) {},
    )
    Box(Modifier.matchParentSize().graphicsLayer { alpha = reveal }) {
        NoteCircle(controller, Modifier.align(Alignment.Center))
        CameraControls(controller, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 12.dp))
    }
}

@Composable
private fun NoteCircle(controller: VideoNoteController, modifier: Modifier) {
    Box(
        modifier
            .size(CIRCLE)
            .drawWithContent {
                drawContent()
                val progress = (controller.elapsedMs.toFloat() / VideoNoteController.MAX_MILLIS).coerceIn(0f, 1f)
                if (progress <= 0f) return@drawWithContent
                val stroke = RING.toPx()
                drawArc(
                    color = Color.White,
                    startAngle = -90f,
                    sweepAngle = 360f * progress,
                    useCenter = false,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            },
    ) {
        NotePreview(controller.recorder, Modifier.padding(5.dp).fillMaxSize().clip(CircleShape))
    }
}

/**
 * The camera's picture, drawn by the recorder's GL thread into a TextureView — a view that,
 * unlike a SurfaceView, can be clipped to a circle. The view gives its texture away and the
 * recorder releases it once no frame can reach it any more.
 */
@Composable
private fun NotePreview(recorder: VideoNoteRecorder?, modifier: Modifier) {
    if (recorder == null) return
    key(recorder) {
        AndroidView(
            factory = { context -> TextureView(context).apply { surfaceTextureListener = PreviewHandOff(recorder) } },
            modifier = modifier,
        )
    }
}

private class PreviewHandOff(private val recorder: VideoNoteRecorder) : TextureView.SurfaceTextureListener {
    private var handedOver = false

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        handedOver = recorder.attachPreview(texture)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        if (!handedOver) return true
        recorder.detachPreview()
        return false
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}

/** The original's `_CameraControls`: flip, and the torch when this camera has one. */
@Composable
private fun CameraControls(controller: VideoNoteController, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    KometPill(
        color = cs.surfaceContainerHighest,
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        padding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        elevated = true,
    ) {
        Row {
            ControlButton(onClick = controller::flipCamera) {
                SymbolIcon(Symbols.flip_camera_ios, color = cs.onSurface, size = 24.dp, fill = true)
            }
            if (controller.hasFlash) {
                ControlButton(onClick = controller::toggleFlash) {
                    LottieSlashIcon(
                        asset = FLASH_ICON,
                        slashed = !controller.flashOn,
                        color = if (controller.flashOn) cs.primary else cs.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 26.dp),
                onClick = onClick,
            )
            .padding(8.dp),
    ) {
        content()
    }
}

private val CIRCLE = 260.dp
private val RING = 4.dp
private const val REVEAL_MILLIS = 260
private const val OVERLAY_SIGMA = 18f
private const val FLASH_ICON = "lottie/ic_flash_on_to_off.json"
