package pw.komet.app.core.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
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
import kolibri.sdk.CallAudioEnded
import kolibri.sdk.VideoFrameInfoHolder
import kolibri.sdk.VideoRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class CameraCaptureFailure(val reason: String) : Exception()

class CallVideo internal constructor(private val sdk: CallAudio) {
    private val reader = Mutex()
    private val frames by lazy { PeerFrameBuffer { pixels, info -> sdk.readVideoInto(pixels, info, timeoutMs = 150) } }
    private val publisher = Mutex()
    private val analysis = Dispatchers.Default.limitedParallelism(1)

    internal suspend fun receive(
        size: () -> VideoSize?,
        draw: (VideoFrameInfoHolder, ByteArray) -> Boolean,
        visible: (Boolean) -> Unit,
    ) = receive(size, { sdk.requestVideo(it.width, it.height) }, draw, visible)

    internal suspend fun receiveGroup(
        layout: () -> Map<String, VideoSize>?,
        draw: (VideoFrameInfoHolder, ByteArray) -> Boolean,
        visible: (Boolean) -> Unit,
    ) = receive(layout, { sources ->
        sdk.requestVideoLayout(sources.map { (source, size) -> VideoRequest(source, size.width, size.height) })
    }, draw, visible)

    private suspend fun <T : Any> receive(
        next: () -> T?,
        request: (T) -> Unit,
        draw: (VideoFrameInfoHolder, ByteArray) -> Boolean,
        visible: (Boolean) -> Unit,
    ) = reader.withLock {
        withContext(Dispatchers.IO) {
            var requested: T? = null
            try {
                while (isActive) {
                    val view = next()
                    if (view == null) {
                        if (requested != null) {
                            sdk.stopVideo()
                            requested = null
                        }
                        delay(50)
                        continue
                    }
                    if (requested != view) {
                        request(view)
                        requested = view
                    }
                    val frame = frames.read() ?: continue
                    if (!isActive) break
                    if (draw(frame, frames.pixels)) visible(true)
                }
            } catch (_: CallAudioEnded) {
                return@withContext
            } finally {
                visible(false)
                if (requested != null) runCatching { sdk.stopVideo() }
            }
        }
    }

    internal suspend fun capture(
        context: Context,
        owner: LifecycleOwner,
        display: Display,
        front: Boolean,
        groupFrames: ((front: Boolean) -> (CameraPixels) -> Unit)? = null,
        onCanFlip: (Boolean) -> Unit,
        onPreview: (SurfaceRequest?) -> Unit,
    ): Unit = publisher.withLock {
        val provider = ProcessCameraProvider.awaitInstance(context)
        val selfie = CameraSelector.DEFAULT_FRONT_CAMERA
        val rear = CameraSelector.DEFAULT_BACK_CAMERA
        val hasFront = provider.hasCamera(selfie)
        val hasBack = provider.hasCamera(rear)
        onCanFlip(hasFront && hasBack)
        check(hasFront || hasBack)
        val useFront = hasFront && (front || !hasBack)
        val selector = if (useFront) selfie else rear
        val preset = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(Size(640, 360), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .setResolutionFilter { sizes, _ -> sizes.filter { maxOf(it.width, it.height) <= 1280 && minOf(it.width, it.height) <= 720 } }
            .build()
        val preview = if (groupFrames == null) {
            Preview.Builder().setResolutionSelector(preset).setTargetRotation(display.rotation).build()
        } else null
        val frames = ImageAnalysis.Builder().setResolutionSelector(preset).setTargetRotation(display.rotation)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        val displays = context.getSystemService(DisplayManager::class.java)
        val rotation = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != display.displayId) return
                preview?.targetRotation = display.rotation
                frames.targetRotation = display.rotation
            }
        }
        val failed = CompletableDeferred<CameraCaptureFailure>()
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        val sender = CameraSender(sdk, failed, groupFrames?.invoke(useFront))
        check(CallService.setCamera(true))
        try {
            preview?.setSurfaceProvider { request ->
                if (sender.running) onPreview(request) else request.willNotProvideSurface()
            }
            frames.setAnalyzer(analysis.asExecutor(), sender)
            val camera = if (preview == null) {
                provider.bindToLifecycle(owner, selector, frames)
            } else {
                provider.bindToLifecycle(owner, selector, preview, frames)
            }
            val state = camera.cameraInfo.cameraState
            coroutineScope {
                val errors = CallCameraErrors(this) { failed.complete(CameraCaptureFailure("CameraState: $it")) }
                val observer = Observer<CameraState> { errors.update(it.error?.code) }
                try {
                    state.observe(owner, observer)
                    displays.registerDisplayListener(rotation, null)
                    throw failed.await()
                } finally {
                    state.removeObserver(observer)
                    displays.unregisterDisplayListener(rotation)
                }
            }
        } finally {
            sender.running = false
            frames.clearAnalyzer()
            preview?.setSurfaceProvider(null)
            if (preview == null) provider.unbind(frames) else provider.unbind(preview, frames)
            onPreview(null)
            CallService.setCamera(false)
            withContext(NonCancellable + analysis) { runCatching { sdk.stopCamera() } }
        }
    }
}

private class CameraSender(
    private val sdk: CallAudio,
    private val failed: CompletableDeferred<CameraCaptureFailure>,
    private val groupFrame: ((CameraPixels) -> Unit)?,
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
            if (!running) return
            sdk.writeCamera(buffer.upright.width, buffer.upright.height, buffer.i420)
            if (running) groupFrame?.invoke(buffer)
        } catch (e: Exception) {
            failed.complete(CameraCaptureFailure("frame processing: ${e.javaClass.simpleName}"))
        } finally {
            image.close()
        }
    }
}
