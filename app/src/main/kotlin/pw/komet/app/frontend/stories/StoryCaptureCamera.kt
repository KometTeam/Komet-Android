package pw.komet.app.frontend.stories

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import pw.komet.app.data.media.PickedMediaStore

private const val TAG = "StoryCaptureCamera"

/** One lens and capture mode. Bind only the use case the camera must deliver alongside its preview. */
internal class StoryCaptureCamera(
    private val context: Context,
    private val onCaptured: (Uri, Boolean) -> Unit,
    private val onError: () -> Unit,
) {
    var surface by mutableStateOf<SurfaceRequest?>(null)
        private set
    var ready by mutableStateOf(false)
        private set
    var unavailable by mutableStateOf(false)
        private set
    var canFlip by mutableStateOf(false)
        private set
    var hasFlash by mutableStateOf(false)
        private set
    var torch by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var recording by mutableStateOf(false)
        private set
    var elapsedSeconds by mutableLongStateOf(0L)
        private set
    private var attached = false
    private var camera: Camera? = null
    private var photo: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var preview: Preview? = null
    private var recorder: Recorder? = null
    private var currentRecording: Recording? = null
    private val executor = ContextCompat.getMainExecutor(context)

    private var rotation = android.view.Surface.ROTATION_0

    fun setRotation(value: Int) {
        rotation = value
        preview?.targetRotation = value
        photo?.targetRotation = value
        videoCapture?.targetRotation = value
    }

    suspend fun bind(owner: LifecycleOwner, front: Boolean, video: Boolean) {
        try {
            val provider = ProcessCameraProvider.awaitInstance(context)
            val back = CameraSelector.DEFAULT_BACK_CAMERA
            val selfie = CameraSelector.DEFAULT_FRONT_CAMERA
            val hasBack = provider.hasCamera(back)
            val hasFront = provider.hasCamera(selfie)
            canFlip = hasBack && hasFront
            val selector = when {
                front && hasFront -> selfie
                hasBack -> back
                hasFront -> selfie
                else -> { unavailable = true; return }
            }
            val preview = Preview.Builder().setTargetAspectRatio(AspectRatio.RATIO_16_9).setTargetRotation(rotation).build()
            this.preview = preview
            val capture: UseCase = if (video) {
                val quality = QualitySelector.fromOrderedList(listOf(Quality.FHD, Quality.HD, Quality.SD), FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
                val output = Recorder.Builder().setQualitySelector(quality).setAspectRatio(AspectRatio.RATIO_16_9).build()
                recorder = output
                VideoCapture.withOutput(output).also { it.targetRotation = rotation; videoCapture = it }
            } else {
                ImageCapture.Builder().setTargetAspectRatio(AspectRatio.RATIO_16_9).setTargetRotation(rotation)
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build().also { photo = it }
            }
            preview.setSurfaceProvider { request -> if (attached) surface = request else request.willNotProvideSurface() }
            attached = true
            try {
                camera = provider.bindToLifecycle(owner, selector, preview, capture)
                hasFlash = camera?.cameraInfo?.hasFlashUnit() == true
                ready = true
                awaitCancellation()
            } finally {
                attached = false
                ready = false
                currentRecording?.stop()
                provider.unbind(preview, capture)
                surface = null
                camera = null
                photo = null
                recorder = null
                videoCapture = null
                this.preview = null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Camera binding failed", error)
            unavailable = true
        }
    }

    fun toggleTorch() {
        val bound = camera ?: return
        if (!hasFlash || busy) return
        val newValue = !torch
        val result = bound.cameraControl.enableTorch(newValue)
        result.addListener({
            if (attached) {
                try { result.get(); torch = newValue } catch (_: Exception) { onError() }
            }
        }, executor)
    }

    fun takePhoto() {
        val capture = photo
        if (capture == null || !ready || busy) {
            Log.w(TAG, "Photo shutter unavailable (bound=${capture != null}, ready=$ready, busy=$busy)")
            return
        }
        val target = PickedMediaStore.newShot(context)
        busy = true
        val output = ImageCapture.OutputFileOptions.Builder(target).build()
        try {
            capture.takePicture(output, executor, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    busy = false
                    if (attached) onCaptured(Uri.fromFile(target), false) else target.delete()
                }
                override fun onError(error: ImageCaptureException) {
                    Log.w(TAG, "Photo capture failed", error)
                    target.delete()
                    busy = false
                    if (attached) this@StoryCaptureCamera.onError()
                }
            })
        } catch (error: Exception) {
            Log.w(TAG, "Photo capture could not start", error)
            target.delete()
            busy = false
            onError()
        }
    }

    @SuppressLint("MissingPermission") // The caller checks RECORD_AUDIO immediately before requesting audio.
    fun startVideo(audio: Boolean, maxSeconds: Int) {
        val output = recorder
        if (output == null || !ready || busy) {
            Log.w(TAG, "Video shutter unavailable (bound=${output != null}, ready=$ready, busy=$busy)")
            return
        }
        val target = PickedMediaStore.newEditedVideo(context)
        val options = FileOutputOptions.Builder(target).setDurationLimitMillis(maxSeconds.coerceAtLeast(1) * 1000L).build()
        busy = true
        recording = true
        elapsedSeconds = 0
        try {
            val pending = output.prepareRecording(context, options)
            currentRecording = (if (audio) pending.withAudioEnabled() else pending).start(executor) { event ->
                when (event) {
                    is VideoRecordEvent.Status -> elapsedSeconds = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                    is VideoRecordEvent.Finalize -> {
                        currentRecording = null
                        busy = false
                        recording = false
                        val usable = !event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                        if (attached && usable && target.length() > 0) onCaptured(Uri.fromFile(target), true)
                        else {
                            target.delete()
                            if (attached) {
                                Log.w(TAG, "Video capture failed (code=${event.error})", event.cause)
                                onError()
                            }
                        }
                    }
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "Video capture could not start", error)
            target.delete()
            busy = false
            recording = false
            onError()
        }
    }

    fun stopVideo() {
        if (recording) {
            recording = false
            currentRecording?.stop()
        }
    }
}
