package pw.komet.app.data.media.note

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.MediaCodecInfo
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.view.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The original's native `VideoNoteRecorder`: the camera streams its ordinary frame into an
 * OES texture, a shader cuts the central square out of it, and the square is drawn both into
 * the preview and into the encoder — 480×480 H.264 High at level 3 and 1 Mbit/s, AAC mono at
 * 48 kHz, the official client's output. Its comment is the reason the pipeline exists at all:
 * that output passes the server's validator, a media3 transcode does not.
 *
 * Deviations: the encoder is MediaCodec and a muxer rather than MediaRecorder, which cannot be
 * held to limited colour range (see [NoteEncoder]); suspend functions replace the method
 * channel; and the preview is a surface the screen attaches and detaches — the GL context is
 * kept current on a 1×1 pbuffer meanwhile — instead of a texture that exists from the moment
 * the camera opens.
 *
 * Camera callbacks run on one thread and GL on another; every GL call happens on the latter.
 */
class VideoNoteRecorder(
    private val context: Context,
    edge: Int = DEFAULT_EDGE,
    fps: Int = DEFAULT_FPS,
) {
    val edge = edge.coerceIn(240, 1080)
    private val fps = fps.coerceIn(24, 60)

    var hasFlash = false
        private set
    var frontFacing = true
        private set

    /** Called on the main thread when the system takes the camera away. */
    var onLost: (() -> Unit)? = null

    private val manager = context.getSystemService(CameraManager::class.java)
    private var cameraId = ""
    private var frame = CameraSize(1280, 720)
    private var exposure: Range<Int>? = null
    private var hasOis = false
    private var hasEis = false
    private var torch = false

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var request: CaptureRequest.Builder? = null
    private var encoder: NoteEncoder? = null
    private var output: File? = null

    private var egl: EglCore? = null
    private var idle: NoteEglSurface? = null
    private var preview: NoteEglSurface? = null
    private var previewTexture: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var recordTarget: NoteEglSurface? = null
    private var program: OesProgram? = null
    private var texture = 0
    private var cameraTexture: SurfaceTexture? = null
    private var cameraInput: Surface? = null
    private val transform = FloatArray(16)

    @Volatile private var recording = false

    /** Opens the camera facing [front] — or the other one, when there is no such camera. */
    @SuppressLint("MissingPermission")
    suspend fun open(front: Boolean): NoteCameraResult {
        if (!select(front) && !select(!front)) return NoteCameraResult.NoCamera
        return try {
            cameraThread = HandlerThread("VideoNoteCamera").apply { start() }
            cameraHandler = Handler(cameraThread!!.looper)
            glThread = HandlerThread("VideoNoteGL").apply { start() }
            glHandler = Handler(glThread!!.looper)
            onGl { setUpGl() }
            startCamera()
            NoteCameraResult.Opened
        } catch (error: Exception) {
            Log.w(TAG, "camera did not open", error)
            NoteCameraResult.Failed
        }
    }

    /**
     * The preview draws into [texture] from the next frame on. When this answers true the
     * texture is the recorder's: it is released on the GL thread once no frame can reach it.
     */
    fun attachPreview(texture: SurfaceTexture): Boolean {
        val handler = glHandler ?: return false
        return handler.post {
            val core = egl ?: return@post texture.release()
            releasePreview()
            texture.setDefaultBufferSize(edge, edge)
            previewTexture = texture
            val surface = Surface(texture)
            previewSurface = surface
            preview = runCatching { core.window(surface, recordable = false) }
                .onFailure { Log.w(TAG, "preview surface failed", it) }
                .getOrNull()
        }
    }

    fun detachPreview() {
        glHandler?.post { releasePreview() }
    }

    /** Starts writing to [target]; false when the encoder could not be set up. */
    @SuppressLint("MissingPermission")
    suspend fun start(target: File): Boolean {
        if (device == null || egl == null || recording) return false
        return try {
            val created = withContext(Dispatchers.IO) {
                NoteEncoder(target, edge, fps, NoteCameraChoice.bitrate(edge, fps), avcLevel())
            }
            encoder = created
            output = target
            onGl { recordTarget = checkNotNull(egl).window(created.surface, recordable = true) }
            withContext(Dispatchers.IO) { created.start() }
            recording = true
            true
        } catch (error: Exception) {
            Log.w(TAG, "recording did not start", error)
            runCatching { onGl { releaseRecordTarget() } }
            encoder?.release()
            encoder = null
            output = null
            target.delete()
            false
        }
    }

    /** Finishes the file and drops its edit lists; null when nothing usable was written. */
    suspend fun stop(): File? {
        if (!recording) return null
        recording = false
        onGl { releaseRecordTarget() }
        val finished = encoder
        val file = output
        encoder = null
        output = null
        return withContext(Dispatchers.IO) {
            val written = finished?.stop() == true
            if (!written || file == null) {
                file?.delete()
                return@withContext null
            }
            runCatching { Mp4EditList.strip(file) }.onFailure { Log.w(TAG, "edit list not stripped", it) }
            file
        }
    }

    /** Swaps cameras, mid-recording too: only the camera and its session are replaced. */
    suspend fun switchCamera(): Boolean {
        if (device == null || egl == null) return false
        val target = !frontFacing
        closeCamera()
        if (!select(target)) {
            select(!target)
        }
        return try {
            onGl { cameraTexture?.setDefaultBufferSize(frame.width, frame.height) }
            startCamera()
            true
        } catch (error: Exception) {
            Log.w(TAG, "camera did not switch", error)
            false
        }
    }

    /** Answers whether the torch is now on. */
    fun setTorch(on: Boolean): Boolean {
        val builder = request ?: return false
        val current = session ?: return false
        if (!hasFlash) return false
        torch = on
        return try {
            applyTorch(builder)
            current.setRepeatingRequest(builder.build(), null, cameraHandler)
            torch
        } catch (error: Exception) {
            Log.w(TAG, "torch failed", error)
            torch = false
            false
        }
    }

    fun close() {
        recording = false
        closeCamera()
        val handler = glHandler
        encoder?.release()
        encoder = null
        handler?.post {
            releaseRecordTarget()
            releasePreview()
            runCatching { cameraTexture?.release() }
            runCatching { cameraInput?.release() }
            runCatching { idle?.release() }
            runCatching { program?.release() }
            runCatching { egl?.release() }
            cameraTexture = null
            cameraInput = null
            idle = null
            program = null
            egl = null
            output?.delete()
            output = null
        }
        glThread?.quitSafely()
        cameraThread?.quitSafely()
        glThread = null
        glHandler = null
        cameraThread = null
        cameraHandler = null
    }

    private suspend fun <T> onGl(block: () -> T): T =
        withContext(checkNotNull(glHandler) { "the GL thread is gone" }.asCoroutineDispatcher()) { block() }

    private fun select(front: Boolean): Boolean {
        val facing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = manager.cameraIdList.firstOrNull { id ->
            manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == facing
        } ?: return false
        val traits = manager.getCameraCharacteristics(id)
        cameraId = id
        frontFacing = front
        val map = traits.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(SurfaceTexture::class.java).orEmpty().map { CameraSize(it.width, it.height) }
        frame = NoteCameraChoice.outputSize(sizes, edge)
        val ranges = traits.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
        exposure = NoteCameraChoice.fpsRange(ranges.map { FpsRange(it.lower, it.upper) }, fps)
            ?.let { Range(it.lower, it.upper) }
        hasOis = traits.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            ?.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
        hasEis = traits.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
            ?.contains(CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
        hasFlash = traits.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        if (!hasFlash) torch = false
        return true
    }

    private fun setUpGl() {
        val core = EglCore()
        egl = core
        idle = core.pbuffer().also { it.makeCurrent() }
        val shader = OesProgram()
        program = shader
        texture = shader.createTexture()
        val input = SurfaceTexture(texture)
        input.setDefaultBufferSize(frame.width, frame.height)
        input.setOnFrameAvailableListener({ drawFrame() }, glHandler)
        cameraTexture = input
        cameraInput = Surface(input)
    }

    private fun drawFrame() {
        val input = cameraTexture ?: return
        val shader = program ?: return
        try {
            (preview ?: idle)?.makeCurrent()
            input.updateTexImage()
            input.getTransformMatrix(transform)
        } catch (error: Exception) {
            Log.w(TAG, "frame dropped", error)
            return
        }
        preview?.let { target ->
            GLES20.glViewport(0, 0, target.width, target.height)
            shader.draw(texture, transform, frame.width, frame.height, frontFacing)
            target.swap()
        }
        if (recording) {
            recordTarget?.let { target ->
                target.makeCurrent()
                GLES20.glViewport(0, 0, edge, edge)
                shader.draw(texture, transform, frame.width, frame.height, frontFacing)
                target.presentAt(System.nanoTime())
                target.swap()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun startCamera() {
        val opened = suspendCancellableCoroutine { continuation ->
            manager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (continuation.isActive) continuation.resume(camera) else camera.close()
                    }

                    override fun onDisconnected(camera: CameraDevice) = lose(camera, continuation)

                    override fun onError(camera: CameraDevice, error: Int) = lose(camera, continuation)
                },
                cameraHandler,
            )
        }
        device = opened
        val input = checkNotNull(cameraInput) { "the camera surface is gone" }
        val configured = suspendCancellableCoroutine { continuation ->
            @Suppress("DEPRECATION")
            opened.createCaptureSession(
                listOf(input),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(created: CameraCaptureSession) {
                        continuation.resume(created)
                    }

                    override fun onConfigureFailed(created: CameraCaptureSession) {
                        continuation.resumeWithException(CameraAccessException(CameraAccessException.CAMERA_ERROR))
                    }
                },
                cameraHandler,
            )
        }
        session = configured
        val builder = opened.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
        builder.addTarget(input)
        exposure?.let { builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        if (hasOis) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
        } else if (hasEis) {
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        }
        applyTorch(builder)
        request = builder
        configured.setRepeatingRequest(builder.build(), null, cameraHandler)
    }

    private fun lose(camera: CameraDevice, continuation: kotlinx.coroutines.CancellableContinuation<CameraDevice>) {
        camera.close()
        if (continuation.isActive) {
            continuation.resumeWithException(CameraAccessException(CameraAccessException.CAMERA_DISCONNECTED))
            return
        }
        if (device === camera) {
            device = null
            session = null
            request = null
            Handler(context.mainLooper).post { onLost?.invoke() }
        }
    }

    private fun applyTorch(builder: CaptureRequest.Builder) {
        builder.set(
            CaptureRequest.FLASH_MODE,
            if (torch && hasFlash) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF,
        )
    }

    private fun closeCamera() {
        runCatching { session?.close() }
        session = null
        request = null
        runCatching { device?.close() }
        device = null
    }

    /** The lowest AVC level that holds the size and rate — level 3, the client's, for 480@30. */
    private fun avcLevel(): Int = when {
        edge <= 480 && fps <= 30 -> MediaCodecInfo.CodecProfileLevel.AVCLevel3
        edge <= 720 && fps <= 30 -> MediaCodecInfo.CodecProfileLevel.AVCLevel31
        edge <= 720 -> MediaCodecInfo.CodecProfileLevel.AVCLevel32
        fps <= 30 -> MediaCodecInfo.CodecProfileLevel.AVCLevel4
        else -> MediaCodecInfo.CodecProfileLevel.AVCLevel42
    }

    private fun releaseRecordTarget() {
        runCatching { recordTarget?.release() }
        recordTarget = null
    }

    private fun releasePreview() {
        idle?.makeCurrent()
        runCatching { preview?.release() }
        preview = null
        runCatching { previewSurface?.release() }
        previewSurface = null
        runCatching { previewTexture?.release() }
        previewTexture = null
    }

    companion object {
        private const val TAG = "VideoNoteRecorder"
        const val DEFAULT_EDGE = 480
        const val DEFAULT_FPS = 30
    }
}

sealed interface NoteCameraResult {
    data object Opened : NoteCameraResult
    data object NoCamera : NoteCameraResult
    data object Failed : NoteCameraResult
}
