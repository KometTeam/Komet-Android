package pw.komet.app.frontend.stories

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.config.AppearanceConfig
import pw.komet.app.data.media.*
import pw.komet.app.frontend.chats.chat.attach.formatDurationMmSs
import pw.komet.app.frontend.widgets.*

private val ShutterRed = Color(0xFFFF454B)
private val ControlScrim = Color.Black.copy(alpha = .58f)

private fun Context.hasPermission(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** Gallery URIs must be imported. A successful capture transfers its app-owned file directly to the draft. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoryCaptureScreen(
    enabled: Boolean,
    maxVideoSeconds: Int,
    controlsMotion: Modifier,
    onBack: () -> Unit,
    onGalleryItem: (Uri) -> Unit,
    onCaptured: (Uri, Boolean) -> Unit,
    onSystemPicker: () -> Unit,
    onText: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateAsState()
    val activity = LocalActivity.current
    val view = LocalView.current
    val navigator = LocalScreenNavigator.current
    var gallery by rememberSaveable { mutableStateOf(false) }
    var gallerySelection by remember { mutableStateOf<GalleryItem?>(null) }
    var leavingWithCapture by remember { mutableStateOf(false) }
    var front by rememberSaveable { mutableStateOf(false) }
    var video by rememberSaveable { mutableStateOf(false) }
    var holdVideo by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    var muted by rememberSaveable { mutableStateOf(false) }
    var cameraGranted by remember { mutableStateOf(context.hasPermission(Manifest.permission.CAMERA)) }
    var micGranted by remember { mutableStateOf(context.hasPermission(Manifest.permission.RECORD_AUDIO)) }
    var cameraAsked by rememberSaveable { mutableStateOf(false) }
    var micAsked by rememberSaveable { mutableStateOf(false) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cameraGranted = it }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it; muted = !it }
    LaunchedEffect(lifecycle) {
        if (lifecycle == Lifecycle.State.RESUMED) {
            cameraGranted = context.hasPermission(Manifest.permission.CAMERA)
            micGranted = context.hasPermission(Manifest.permission.RECORD_AUDIO)
        }
    }
    fun askCamera() {
        if (cameraAsked && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)) {
            context.startIfPossible(GalleryPermissions.appSettings(context))
        } else {
            cameraAsked = true
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }
    fun toggleMic() {
        if (micGranted) {
            muted = !muted
        } else if (micAsked && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)) {
            context.startIfPossible(GalleryPermissions.appSettings(context))
        } else {
            micAsked = true
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    var revision by remember { mutableIntStateOf(0) }
    val visiblePage = !gallery && gallerySelection == null && !LocalScreenHidden.current.value && navigator?.closing != true
    val visible = enabled && visiblePage
    // Keep the live surface under the editor's crossfade only after this camera has handed off its file.
    val operating = (enabled || leavingWithCapture) && visiblePage && cameraGranted && lifecycle == Lifecycle.State.RESUMED
    val movieMode = video || holdVideo
    val accept by rememberUpdatedState(onCaptured)
    val acceptsMedia by rememberUpdatedState(visible)
    val notify by rememberUpdatedState(LocalShowNotification.current)
    val failed = stringResource(R.string.story_capture_failed)
    val camera = remember(operating, front, movieMode, owner, revision) {
        StoryCaptureCamera(context, { uri, isVideo ->
            if (acceptsMedia && owner.lifecycle.currentState == Lifecycle.State.RESUMED) {
                leavingWithCapture = true
                accept(uri, isVideo)
            } else PickedMediaStore.discard(uri)
        }, { notify(failed) })
    }
    DisposableEffect(camera, view, operating) {
        val displays = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) = Unit
            override fun onDisplayRemoved(id: Int) = Unit
            override fun onDisplayChanged(id: Int) {
                view.display?.takeIf { it.displayId == id }?.let { camera.setRotation(it.rotation) }
            }
        }
        if (operating) {
            camera.setRotation(view.display?.rotation ?: Surface.ROTATION_0)
            displays.registerDisplayListener(listener, null)
        }
        onDispose { if (operating) displays.unregisterDisplayListener(listener) }
    }
    LaunchedEffect(camera) {
        if (operating) camera.bind(owner, front, movieMode)
    }
    LaunchedEffect(operating) { if (!operating) { holding = false; holdVideo = false } }
    val sound = !muted && micGranted
    fun startRecording() = camera.startVideo(sound && context.hasPermission(Manifest.permission.RECORD_AUDIO), maxVideoSeconds)
    LaunchedEffect(holdVideo, camera.ready) {
        if (holding && holdVideo && camera.ready) startRecording()
    }
    // A held photo shutter temporarily uses the video use case. Keep it bound until Finalize.
    LaunchedEffect(camera.busy, holding, camera.unavailable) {
        if (!leavingWithCapture && !holding && !camera.busy && holdVideo) holdVideo = false
    }
    val canStart = visible && camera.ready && !camera.busy
    val flip = { if (canStart && camera.canFlip) front = !front }
    var latest by remember { mutableStateOf<GalleryItem?>(null) }
    LaunchedEffect(gallery, lifecycle) {
        if (lifecycle != Lifecycle.State.RESUMED || gallery) return@LaunchedEffect
        latest = if (GalleryPermissions.current(context) == GalleryAccess.Denied) null else try {
            GallerySource(context).page(0, 1).items.firstOrNull()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { null }
    }

    // The top-level close discards a pending capture. CameraX finalizers only hand off files to a live page.
    BackHandler(enabled = !gallery && camera.busy) { if (camera.recording) camera.stopVideo() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        val landscape = maxWidth > maxHeight
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0xFF17171A))) {
                val request = camera.surface
                if (request != null) {
                    CameraXViewfinder(surfaceRequest = request, implementationMode = ImplementationMode.EMBEDDED,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Box(Modifier.matchParentSize()
                    .background(Brush.verticalGradient(listOf(ControlScrim, Color.Transparent, Color.Transparent, ControlScrim)))
                    .pointerInput(canStart, camera.canFlip) { detectTapGestures(onDoubleTap = { flip() }) }
                    .pointerInput(enabled, camera.busy) {
                        if (enabled && !camera.busy) {
                            var distance = 0f
                            detectVerticalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                                if (distance < -56.dp.toPx()) gallery = true
                            }) { _, dy -> distance += dy }
                        }
                    })
                if (!cameraGranted || camera.unavailable) {
                    Column(Modifier.align(Alignment.Center).widthIn(max = 300.dp).padding(horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(if (cameraGranted) R.string.story_capture_unavailable else R.string.story_capture_camera_permission),
                            color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { if (cameraGranted) revision++ else askCamera() }, enabled = enabled) {
                            Text(stringResource(if (cameraGranted) R.string.story_capture_retry else R.string.story_capture_allow))
                        }
                    }
                }
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    CaptureControl(Symbols.close, R.string.tab_bar_back, enabled && !camera.busy, onBack)
                    Spacer(Modifier.weight(1f))
                    if (camera.recording) {
                        Text(formatDurationMmSs(camera.elapsedSeconds * 1000), Modifier.background(ControlScrim, CircleShape)
                            .padding(horizontal = 12.dp, vertical = 6.dp), color = Color.White)
                    } else {
                        if (movieMode && cameraGranted) {
                            CaptureControl(if (sound) Symbols.mic else Symbols.volume_off,
                                if (sound) R.string.story_capture_mute else R.string.story_capture_unmute,
                                enabled && !camera.busy, { toggleMic() })
                        }
                        if (camera.hasFlash) CaptureControl(if (camera.torch) Symbols.flash_on else Symbols.flash_off,
                            R.string.story_capture_flash, canStart, camera::toggleTorch)
                        CaptureControl(Symbols.text_fields, R.string.story_publish_text, enabled && !camera.busy, onText)
                    }
                }
                Row(modifier = Modifier.align(if (landscape) Alignment.BottomEnd else Alignment.BottomCenter).then(controlsMotion)
                    .padding(horizontal = 12.dp, vertical = if (landscape) 4.dp else 12.dp)
                    .widthIn(max = if (landscape) 224.dp else 380.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    val galleryLabel = stringResource(R.string.story_capture_gallery)
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(ControlScrim)
                        .semantics { contentDescription = galleryLabel }
                        .clickable(enabled = enabled && !camera.busy, role = Role.Button) { gallery = true },
                        contentAlignment = Alignment.Center) {
                        val thumbnail = latest
                        if (thumbnail == null) SymbolIcon(Symbols.photo_library, Color.White, Modifier.clearAndSetSemantics {})
                        else StoryGalleryThumbnail(thumbnail, null, Modifier.fillMaxSize())
                    }
                    CaptureShutter(movieMode, camera.recording, canStart || camera.recording,
                        onTap = {
                            when {
                                camera.recording -> camera.stopVideo()
                                video -> camera.startVideo(sound && context.hasPermission(Manifest.permission.RECORD_AUDIO), maxVideoSeconds)
                                else -> camera.takePhoto()
                            }
                        },
                        onHold = {
                            if (canStart) {
                                if (!micGranted && !micAsked && !muted) {
                                    video = true
                                    toggleMic()
                                } else {
                                    holding = true
                                    holdVideo = true
                                }
                            }
                        },
                        onRelease = {
                            if (holding) {
                                holding = false
                                if (camera.recording) camera.stopVideo() else if (!camera.busy) holdVideo = false
                            }
                        })
                    CaptureControl(Symbols.flip_camera_ios, R.string.story_capture_flip, canStart && camera.canFlip, flip)
                }
            }
            Row(controlsMotion.selectableGroup().padding(vertical = if (landscape) 0.dp else 4.dp),
                horizontalArrangement = Arrangement.Center) {
                for (movie in listOf(false, true)) {
                    val selected = video == movie
                    Box(Modifier.heightIn(min = 48.dp).selectable(selected, enabled = enabled && !camera.busy,
                        role = Role.Tab, onClick = {
                            video = movie
                            if (movie && !micGranted && !micAsked && !muted) toggleMic()
                        }).padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center) {
                        Text(stringResource(if (movie) R.string.story_capture_video else R.string.story_capture_photo),
                            style = MaterialTheme.typography.labelLarge, color = if (selected) Color.White else Color.Gray)
                    }
                }
            }
        }
    }
    gallerySelection?.let { selected ->
        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding(), contentAlignment = Alignment.Center) {
            StoryGalleryThumbnail(selected, null, Modifier.aspectRatio(9f / 16f))
        }
    }
    // Releases the handoff if importing failed and the recorder is accepting input again.
    LaunchedEffect(enabled, gallery) { if (enabled && !gallery) gallerySelection = null }
    if (gallery) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        var pickingExternally by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(enabled) {
            if (!enabled && pickingExternally) {
                if (AppearanceConfig.motion) sheet.hide()
                gallery = false
            }
        }
        StoryCaptureGallery(
            sheetState = sheet,
            onDismiss = { if (gallerySelection == null) gallery = false },
            onItem = { item ->
                if (gallerySelection == null) {
                    gallerySelection = item
                    scope.launch {
                        try {
                            if (AppearanceConfig.motion) sheet.hide()
                            gallery = false
                            onGalleryItem(item.uri)
                        } finally {
                            if (gallery) gallerySelection = null
                        }
                    }
                }
            },
            onSystemPicker = {
                if (gallerySelection == null) {
                    pickingExternally = true
                    onSystemPicker()
                }
            },
        )
    }
}

@Composable
private fun CaptureControl(icon: Int, label: Int, enabled: Boolean, onClick: () -> Unit, color: Color = Color.White) {
    val description = stringResource(label)
    Box(Modifier.size(48.dp).clip(CircleShape).background(ControlScrim)
        .semantics { contentDescription = description }.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        SymbolIcon(icon, if (enabled) color else Color.Gray, Modifier.clearAndSetSemantics {})
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CaptureShutter(video: Boolean, recording: Boolean, enabled: Boolean, onTap: () -> Unit,
    onHold: () -> Unit, onRelease: () -> Unit) {
    val release by rememberUpdatedState(onRelease)
    val label = stringResource(when {
        recording -> R.string.story_capture_stop
        video -> R.string.story_capture_record
        else -> R.string.story_capture_take_photo
    })
    val millis = if (AppearanceConfig.motion) 180 else 0
    val fill by animateColorAsState(if (video || recording) ShutterRed else Color.White, tween(millis), label = "Shutter fill")
    val corner by animateDpAsState(if (recording) 7.dp else 40.dp, tween(millis), label = "Shutter corners")
    val inner by animateDpAsState(if (recording) 30.dp else 54.dp, tween(millis), label = "Shutter size")
    Box(Modifier.size(72.dp).border(3.dp, if (enabled) Color.White else Color.Gray, CircleShape)
        .semantics { contentDescription = label }
        .pointerInput(Unit) {
            // Observe the end of a hold without claiming the tap, even if rebinding a use case disables the button.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val pressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                } while (pressed)
                release()
            }
        }.combinedClickable(enabled = enabled, role = Role.Button, onClick = onTap, onLongClick = onHold),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(inner).background(fill.copy(alpha = if (enabled) 1f else .4f), RoundedCornerShape(corner)))
    }
}
