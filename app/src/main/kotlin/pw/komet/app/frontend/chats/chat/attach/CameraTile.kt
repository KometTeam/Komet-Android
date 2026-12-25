package pw.komet.app.frontend.chats.chat.attach

import pw.komet.app.frontend.widgets.startIfPossible
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.storage.Settings
import pw.komet.app.data.media.GalleryPermissions
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

private enum class CameraAccess { Unknown, Granted, Denied }

/**
 * The first cell of the gallery: the camera's live picture and the way into the camera app.
 * A port of the original's `_CameraTile` — the back camera at the same low 320×240 preset,
 * which is why the picture is soft at this size, and the same single permission request:
 * the first time the tile appears it asks, and after a refusal a tap opens the app's system
 * settings. Coming back from there re-reads the answer.
 */
@Composable
fun CameraTile(modifier: Modifier, onCapture: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val access = rememberCameraAccess()
    val preview = rememberCameraPreview(enabled = access == CameraAccess.Granted)
    val denied = access == CameraAccess.Denied

    Box(
        modifier = modifier
            .clipToBounds()
            .background(cs.surfaceContainerHighest)
            .clickableNoRipple {
                when (access) {
                    CameraAccess.Denied -> context.startIfPossible(GalleryPermissions.appSettings(context))
                    CameraAccess.Granted -> onCapture()
                    CameraAccess.Unknown -> Unit
                }
            },
    ) {
        if (preview != null) {
            CameraXViewfinder(
                surfaceRequest = preview,
                implementationMode = ImplementationMode.EMBEDDED,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0x66000000)))),
            )
            SymbolIcon(
                Symbols.photo_camera,
                color = Color.White,
                size = 22.dp,
                weight = 500,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.Center).padding(8.dp),
            ) {
                SymbolIcon(
                    if (denied) Symbols.no_photography else Symbols.photo_camera,
                    color = cs.onSurface,
                    size = 34.dp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        if (denied) R.string.attach_sheet_camera_allow else R.string.attach_sheet_camera,
                    ),
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 14.4.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun rememberCameraAccess(): CameraAccess {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var access by remember { mutableStateOf(CameraAccess.Unknown) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        access = if (granted) CameraAccess.Granted else CameraAccess.Denied
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch {
            when {
                context.cameraGranted() -> access = CameraAccess.Granted
                Settings.claimCameraPermissionAsk(context) -> request.launch(Manifest.permission.CAMERA)
                else -> access = CameraAccess.Denied
            }
        }
    }
    return access
}

/**
 * Bound to the screen's lifecycle, so the camera is released the moment the app leaves —
 * for the camera app itself, among others — and taken back on return; leaving the grid
 * unbinds it for good.
 */
@Composable
private fun rememberCameraPreview(enabled: Boolean): SurfaceRequest? {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    LaunchedEffect(enabled, lifecycleOwner) {
        if (!enabled) return@LaunchedEffect
        val provider = runCatching { ProcessCameraProvider.awaitInstance(context) }.getOrNull()
            ?: return@LaunchedEffect
        val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
            .firstOrNull { runCatching { provider.hasCamera(it) }.getOrDefault(false) }
            ?: return@LaunchedEffect
        val preview = Preview.Builder().setResolutionSelector(LowPreset).build()
        preview.setSurfaceProvider { request = it }
        val bound = runCatching { provider.bindToLifecycle(lifecycleOwner, selector, preview) }.isSuccess
        if (!bound) return@LaunchedEffect
        try {
            awaitCancellation()
        } finally {
            provider.unbind(preview)
            request = null
        }
    }
    return request
}

/** The original's `ResolutionPreset.low` as its CameraX plugin spells it. */
private val LowPreset = ResolutionSelector.Builder()
    .setResolutionStrategy(
        ResolutionStrategy(Size(320, 240), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
    )
    .setAspectRatioStrategy(
        AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO),
    )
    .build()

private fun Context.cameraGranted(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
