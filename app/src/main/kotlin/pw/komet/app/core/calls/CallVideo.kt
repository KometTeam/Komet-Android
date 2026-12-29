package pw.komet.app.core.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.Size
import android.view.Display
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import kolibri.sdk.CallAudio
import kolibri.sdk.VideoFrame
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class CallVideo internal constructor(private val sdk: CallAudio) {
    private val reader = Mutex()
    private val publisher = Mutex()
    private val analysis = Dispatchers.Default.limitedParallelism(1)

    internal suspend fun receive(
        size: () -> VideoSize?,
        draw: (VideoFrame) -> Unit,
        visible: (Boolean) -> Unit,
    ) = reader.withLock {
        withContext(Dispatchers.IO) {
            var requested: VideoSize? = null
            val presence = PeerVideoPresence()
            var shown = false
            try {
                while (isActive) {
                    val view = size()
                    if (view == null) {
                        delay(50)
                        continue
                    }
                    if (requested != view) {
                        sdk.requestVideo(view.width, view.height)
                        requested = view
                    }
                    val frame = sdk.readVideo(timeoutMs = 150)
                    if (!isActive) break
                    if (frame != null) draw(frame)
                    val showing = presence.visible(SystemClock.elapsedRealtime(), frame != null)
                    if (showing != shown) {
                        shown = showing
                        visible(showing)
                    }
                }
            } finally {
                if (shown) visible(false)
                if (requested != null) runCatching { sdk.stopVideo() }
            }
        }
    }

    internal suspend fun capture(
        context: Context,
        owner: LifecycleOwner,
        display: Display,
        front: Boolean,
        onPreview: (SurfaceRequest?, Boolean) -> Unit,
    ): Unit = publisher.withLock {
        val provider = ProcessCameraProvider.awaitInstance(context)
        val selfie = CameraSelector.DEFAULT_FRONT_CAMERA
        val rear = CameraSelector.DEFAULT_BACK_CAMERA
        val hasFront = provider.hasCamera(selfie)
        val hasBack = provider.hasCamera(rear)
        check(hasFront || hasBack)
        val selector = if (hasFront && (front || !hasBack)) selfie else rear
        val preset = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(Size(640, 360), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .setResolutionFilter { sizes, _ -> sizes.filter { maxOf(it.width, it.height) <= 1280 && minOf(it.width, it.height) <= 720 } }
            .build()
        val preview = Preview.Builder().setResolutionSelector(preset).setTargetRotation(display.rotation).build()
        val frames = ImageAnalysis.Builder().setResolutionSelector(preset).setTargetRotation(display.rotation)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        val displays = context.getSystemService(DisplayManager::class.java)
        val rotation = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != display.displayId) return
                preview.targetRotation = display.rotation
                frames.targetRotation = display.rotation
            }
        }
        val failed = CompletableDeferred<Unit>()
        val errors = Observer<CameraState> { if (it.error != null) failed.complete(Unit) }
        val sender = CameraSender(sdk, failed)
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        check(CallService.setCamera(true))
        try {
            preview.setSurfaceProvider { request ->
                if (sender.running) onPreview(request, hasFront && hasBack) else request.willNotProvideSurface()
            }
            frames.setAnalyzer(analysis.asExecutor(), sender)
            val camera = provider.bindToLifecycle(owner, selector, preview, frames)
            val state = camera.cameraInfo.cameraState
            try {
                state.observe(owner, errors)
                displays.registerDisplayListener(rotation, null)
                failed.await()
                error("Camera stopped")
            } finally {
                state.removeObserver(errors)
                displays.unregisterDisplayListener(rotation)
            }
        } finally {
            sender.running = false
            frames.clearAnalyzer()
            preview.setSurfaceProvider(null)
            provider.unbind(preview, frames)
            onPreview(null, false)
            CallService.setCamera(false)
            withContext(NonCancellable + analysis) { runCatching { sdk.stopCamera() } }
        }
    }
}

private class CameraSender(
    private val sdk: CallAudio,
    private val failed: CompletableDeferred<Unit>,
) : ImageAnalysis.Analyzer {
    @Volatile var running = true
    private var pixels: CameraPixels? = null
    private var lastTimestamp = 0L

    override fun analyze(image: ImageProxy) {
        try {
            if (!running || failed.isCompleted) return
            val timestamp = image.imageInfo.timestamp
            if (timestamp > lastTimestamp && timestamp - lastTimestamp < 32_000_000L) return
            lastTimestamp = timestamp
            val rotation = image.imageInfo.rotationDegrees
            val buffer = pixels?.takeIf {
                it.size.width == image.width && it.size.height == image.height && it.rotation == rotation
            } ?: CameraPixels(VideoSize(image.width, image.height), rotation).also { pixels = it }
            image.planes.forEachIndexed { index, plane ->
                buffer.copyPlane(index, plane.buffer, plane.rowStride, plane.pixelStride)
            }
            if (running) sdk.writeCamera(buffer.upright.width, buffer.upright.height, buffer.i420)
        } catch (_: Exception) {
            failed.complete(Unit)
        } finally {
            image.close()
        }
    }
}
