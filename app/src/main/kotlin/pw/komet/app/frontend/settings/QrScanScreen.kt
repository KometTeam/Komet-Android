package pw.komet.app.frontend.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Size as AndroidSize
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.data.links.MaxLink
import pw.komet.app.data.media.GalleryPermissions
import pw.komet.app.frontend.widgets.LocalShowNotification
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily
import java.util.concurrent.Executors

/** A code seen in one analysed frame: its text and its finder patterns' centres on the screen. */
private data class SeenCode(val text: String, val points: List<Offset>)

/**
 * The original's `WebQrScanScreen`: the back camera under a dimmed screen with a frame that moves
 * over the code it sees and turns green, the torch in the bar, and the code handed back once it
 * has held for 720 ms. The original reads codes through `mobile_scanner`; here CameraX analyses
 * frames (4:3, as the preview, so both cover the same field) and `QrLuminance` decodes the
 * luminance plane with zxing. Deviations: the frame returns to its resting place half a second after the code
 * is lost (the original's stays where the code was last), and the connection spinner the original
 * keeps in the corner is not drawn.
 */
@Composable
fun QrScanScreen(onBack: () -> Unit, anyCode: Boolean = false, title: String? = null, onScanned: (String) -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(context.cameraGranted()) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        refused = !ok
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (!granted && context.cameraGranted()) {
            granted = true
            refused = false
        }
    }
    DarkStatusBar()

    var torch by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var failed by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { SymbolIcon(Symbols.chevron_left, color = Color.White, size = 28.dp) }
            BasicText(
                title ?: stringResource(R.string.web_qr_scan_title),
                style = TextStyle(
                    color = Color.White,
                    fontWeight = FontWeight.W600,
                    fontFamily = UnboundedFontFamily,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = 20.sp, stepSize = 0.5.sp),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    val active = camera ?: return@IconButton
                    if (!active.cameraInfo.hasFlashUnit()) return@IconButton
                    torch = !torch
                    active.cameraControl.enableTorch(torch)
                },
            ) {
                SymbolIcon(if (torch) Symbols.flash_on else Symbols.flash_off, color = Color.White)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val density = LocalDensity.current
            val layout = with(density) { Size(maxWidth.toPx(), maxHeight.toPx()) }
            when {
                refused || failed -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.web_qr_scan_camera_unavailable),
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                    )
                    if (refused) {
                        TextButton(
                            onClick = { context.startActivity(GalleryPermissions.appSettings(context)) },
                            modifier = Modifier.padding(top = 8.dp),
                        ) {
                            Text(stringResource(R.string.attach_sheet_camera_allow), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.W600)
                        }
                    }
                }
                granted -> ScannerBody(
                    layout = layout,
                    anyCode = anyCode,
                    onCamera = { camera = it },
                    onFailed = { failed = true },
                    onScanned = onScanned,
                )
            }
            if (!anyCode) {
                Text(
                    stringResource(R.string.web_qr_scan_hint),
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.W500,
                        fontFamily = UnboundedFontFamily,
                        textAlign = TextAlign.Center,
                        shadow = Shadow(Color.Black.copy(alpha = 0.54f), blurRadius = 8f),
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 32.dp, end = 32.dp, bottom = 48.dp),
                )
            }
        }
    }
}

@Composable
private fun ScannerBody(
    layout: Size,
    anyCode: Boolean,
    onCamera: (Camera?) -> Unit,
    onFailed: () -> Unit,
    onScanned: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val scanned by rememberUpdatedState(onScanned)
    val layoutNow by rememberUpdatedState(layout)
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    val resting = QrScanGeometry.defaultFinder(layout)
    var from by remember { mutableStateOf(resting) }
    var to by remember { mutableStateOf(resting) }
    val progress = remember { Animatable(1f) }
    var inView by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf<String?>(null) }
    var handled by remember { mutableStateOf(false) }
    var foreign by remember { mutableStateOf<String?>(null) }
    val showNotification = LocalShowNotification.current
    val notSignIn = stringResource(R.string.web_qr_scan_not_sign_in)
    var lostAt by remember { mutableStateOf(0L) }
    val padding = with(density) { 14.dp.toPx() }

    fun moveTo(target: Rect) {
        if (QrScanGeometry.close(to, target) && !progress.isRunning) return
        from = lerp(from, to, EaseOutCubic.transform(progress.value))
        to = target
        scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(320))
        }
    }

    fun onFrame(seen: SeenCode?) {
        if (handled) return
        val now = System.currentTimeMillis()
        if (seen == null) {
            if (inView && now - lostAt > LOST_AFTER_MILLIS) {
                inView = false
                moveTo(QrScanGeometry.defaultFinder(layoutNow))
            }
            return
        }
        lostAt = now
        val target = QrScanGeometry.finderAround(seen.points, layoutNow, padding)
        val signIn = if (anyCode) seen.text else (MaxLink.parse(seen.text) as? MaxLink.Auth)?.qrLink
        inView = target != null && signIn != null
        moveTo(target ?: QrScanGeometry.defaultFinder(layoutNow))
        if (signIn == null) {
            armed = null
            if (foreign != seen.text) {
                foreign = seen.text
                showNotification(notSignIn)
            }
            return
        }
        if (armed != signIn) {
            armed = signIn
            scope.launch {
                delay(SETTLE_MILLIS)
                if (!handled && armed == signIn) {
                    handled = true
                    scanned(signIn)
                }
            }
        }
    }

    LaunchedEffect(lifecycleOwner) {
        val provider = runCatching { ProcessCameraProvider.awaitInstance(context) }.getOrNull()
        val selector = provider?.let {
            listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                .firstOrNull { selector -> runCatching { it.hasCamera(selector) }.getOrDefault(false) }
        }
        if (provider == null || selector == null) {
            onFailed()
            return@LaunchedEffect
        }
        val mirrored = selector == CameraSelector.DEFAULT_FRONT_CAMERA
        val preview = Preview.Builder().setResolutionSelector(FourByThree).build()
        preview.setSurfaceProvider { request = it }
        val executor = Executors.newSingleThreadExecutor()
        val main = Handler(Looper.getMainLooper())
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(FourByThree)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        val reader = QrFrameReader()
        analysis.setAnalyzer(executor) { image ->
            val seen = reader.read(image, mirrored, layoutNow)
            image.close()
            main.post { onFrame(seen) }
        }
        val bound = runCatching { provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis) }.getOrNull()
        if (bound == null) {
            executor.shutdown()
            onFailed()
            return@LaunchedEffect
        }
        onCamera(bound)
        try {
            awaitCancellation()
        } finally {
            onCamera(null)
            analysis.clearAnalyzer()
            provider.unbind(preview, analysis)
            executor.shutdown()
            request = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        request?.let {
            CameraXViewfinder(
                surfaceRequest = it,
                implementationMode = ImplementationMode.EMBEDDED,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (request != null) {
            val maxRadius = with(density) { 16.dp.toPx() }
            val stroke = with(density) { 3.2.dp.toPx() }
            val blur = with(density) { 3.dp.toPx() }
            Canvas(Modifier.fillMaxSize()) {
                val rect = lerp(from, to, EaseOutCubic.transform(progress.value))
                val radius = QrScanGeometry.cornerRadius(rect, maxRadius)
                val hole = RoundRect(rect, CornerRadius(radius))
                val dim = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero, size))
                    addRoundRect(hole)
                }
                drawPath(dim, Color.Black.copy(alpha = 0.58f))
                drawIntoCanvas { canvas ->
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        style = android.graphics.Paint.Style.STROKE
                        strokeWidth = stroke + 2.5f * density.density
                        strokeCap = android.graphics.Paint.Cap.ROUND
                        color = android.graphics.Color.argb(115, 0, 0, 0)
                        maskFilter = android.graphics.BlurMaskFilter(blurRadius(blur), android.graphics.BlurMaskFilter.Blur.NORMAL)
                    }
                    canvas.nativeCanvas.drawRoundRect(
                        rect.left, rect.top, rect.right, rect.bottom, radius, radius, paint,
                    )
                }
                drawPath(Path().apply { addRoundRect(hole) }, if (inView) SuccessGreen else Color.White, style = Stroke(width = stroke))
            }
        }
    }
}

/** Flutter's blur is a sigma; Android's mask filter takes a radius. */
private fun blurRadius(sigma: Float): Float = ((sigma - 0.5f) / 0.57735f).coerceAtLeast(0.5f)

/** Copies the frame's luminance plane (its buffer kept between frames) and hands it to [QrLuminance]. */
private class QrFrameReader {
    private var bytes = ByteArray(0)

    fun read(image: ImageProxy, mirrored: Boolean, layout: Size): SeenCode? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer.duplicate().apply { rewind() }
        val stride = plane.rowStride
        val width = image.width
        val height = image.height
        val needed = stride * height
        if (bytes.size < needed) bytes = ByteArray(needed)
        buffer.get(bytes, 0, minOf(buffer.remaining(), needed))
        val decoded = QrLuminance.decode(bytes, stride, width, height) ?: return null
        val rotation = image.imageInfo.rotationDegrees
        val points = decoded.points.map { (x, y) ->
            QrScanGeometry.toLayout(Offset(x, y), width, height, rotation, layout, mirrored)
        }
        return SeenCode(decoded.text, points)
    }
}

/** Light bar icons over the black screen, given back on leaving. */
@Composable
private fun DarkStatusBar() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val before = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        onDispose { before?.let { controller.isAppearanceLightStatusBars = it } }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Context.cameraGranted(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private val FourByThree = ResolutionSelector.Builder()
    .setResolutionStrategy(
        ResolutionStrategy(AndroidSize(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
    )
    .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
    .build()

/** The original's `kSuccessGreen`. */
private val SuccessGreen = Color(0xFF2EC36B)
private const val SETTLE_MILLIS = 720L
private const val LOST_AFTER_MILLIS = 500L
