package pw.komet.app.data.media.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Crop
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * One export, the original's `VideoExportSpec`: the trim and the sound, the turn and the part
 * of the turned frame that is kept, the size and bitrate the encoder is asked for, the colour
 * matrix and the picture laid over everything (the drawing and the vignette, already at
 * [output] size).
 */
data class VideoExportSpec(
    val startMs: Long,
    val endMs: Long?,
    val removeAudio: Boolean,
    val output: VideoSize,
    val bitrate: Int,
    val rotationDegrees: Float = 0f,
    val flipH: Boolean = false,
    val deviceCrop: List<Float>? = null,
    val colorMatrix: List<Float>? = null,
    val overlay: Bitmap? = null,
    val fitInsideOutput: Boolean = false,
)

/**
 * Writes an edited video, a port of the original's native `VideoEditor` over media3's
 * `Transformer`.
 *
 * `Transformer` must be started, polled and cancelled on the thread it was built on, so the
 * whole export runs on the main thread and only waits there; the work itself is the codec's.
 * Cancelling the coroutine cancels the export and deletes what was written.
 */
@OptIn(UnstableApi::class)
class VideoExporter(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())

    suspend fun export(
        source: Uri,
        target: File,
        spec: VideoExportSpec,
        onProgress: (Float) -> Unit,
    ): Boolean = withContext(Dispatchers.Main.immediate) {
        val holder = ProgressHolder()
        var active: Transformer? = null
        val progress = launch {
            while (isActive) {
                delay(PROGRESS_POLL_MS)
                val transformer = active ?: continue
                val state = runCatching { transformer.getProgress(holder) }.getOrNull()
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
            }
        }
        val done: Boolean = try {
            suspendCancellableCoroutine<Boolean> { continuation ->
                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
                val transformer = Transformer.Builder(context)
                    .addListener(listener)
                    .setEncoderFactory(encoderFactory(spec.bitrate))
                    .build()
                active = transformer
                continuation.invokeOnCancellation { main.post { runCatching { transformer.cancel() } } }
                val started = runCatching { transformer.start(editedItem(source, spec), target.path) }
                if (started.isFailure && continuation.isActive) continuation.resume(false)
            }
        } catch (cancelled: CancellationException) {
            target.delete()
            throw cancelled
        } finally {
            progress.cancel()
            active = null
        }
        if (!done) target.delete()
        done
    }

    private fun editedItem(source: Uri, spec: VideoExportSpec): EditedMediaItem {
        val clipping = MediaItem.ClippingConfiguration.Builder().apply {
            if (spec.startMs > 0L) setStartPositionMs(spec.startMs)
            spec.endMs?.takeIf { it > 0L }?.let(::setEndPositionMs)
        }.build()
        val item = MediaItem.Builder().setUri(source).setClippingConfiguration(clipping).build()
        return EditedMediaItem.Builder(item)
            .setRemoveAudio(spec.removeAudio)
            .setEffects(Effects(emptyList(), effects(spec)))
            .build()
    }

    /** The original's order: turn, crop the turned frame, scale, colour, then the overlay. */
    private fun effects(spec: VideoExportSpec): List<Effect> = buildList {
        if (spec.flipH || abs(spec.rotationDegrees) > 0.01f) {
            add(
                ScaleAndRotateTransformation.Builder()
                    .setScale(if (spec.flipH) -1f else 1f, 1f)
                    .setRotationDegrees(spec.rotationDegrees)
                    .build(),
            )
        }
        spec.deviceCrop?.takeIf { it.size == 4 }?.let { add(Crop(it[0], it[1], it[2], it[3])) }
        add(
            Presentation.createForWidthAndHeight(
                spec.output.width,
                spec.output.height,
                if (spec.fitInsideOutput) Presentation.LAYOUT_SCALE_TO_FIT else Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
            ),
        )
        spec.colorMatrix?.takeIf { it.size == 16 }?.let { add(FixedColorMatrix(it.toFloatArray())) }
        spec.overlay?.let { add(OverlayEffect(listOf(BitmapOverlay.createStaticBitmapOverlay(it)))) }
    }

    private class FixedColorMatrix(private val values: FloatArray) : RgbMatrix {
        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = values
    }

    private fun encoderFactory(bitrate: Int) = DefaultEncoderFactory.Builder(context)
        .setRequestedVideoEncoderSettings(
            VideoEncoderSettings.Builder()
                .setBitrate(bitrate)
                .setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                .build(),
        )
        .build()

    private companion object {
        const val PROGRESS_POLL_MS = 250L
    }
}
