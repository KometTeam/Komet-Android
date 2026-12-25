package pw.komet.app.frontend.lock

import pw.komet.app.frontend.widgets.TraceOverlay
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.push.AppVisibility
import pw.komet.app.core.security.AppLock
import pw.komet.app.ui.theme.UnboundedFontFamily

private const val ENTER_MILLIS = 620
private const val SOFT_ENTER_MILLIS = 450
private const val EXIT_MILLIS = 300
private const val OPEN_MILLIS = 240

private fun Easing.within(value: Float, begin: Float, end: Float) =
    transform(((value - begin) / (end - begin)).coerceIn(0f, 1f))

/**
 * The original's `AppLockLayer`. The lock screen is a WINDOW of its own, so it also covers the
 * sheets and previews that are windows above the app; what lies under it stops being drawn
 * once it is fully in, which is also why a cold start that is locked never shows a frame of
 * the chats. Locking from inside the app fades it in (450 ms) — from the header's padlock the
 * padlock flies into place and shuts (620 ms) — while a lock that happened in the background
 * is simply there. Unlocking opens the shackle (240 ms), then the screen fades out (300 ms).
 * Back does nothing while it is up, as in the original.
 */
@Composable
fun AppLockLayer(content: @Composable () -> Unit) {
    val locked by AppLock.locked.collectAsStateWithLifecycle()
    val presence = remember { Animatable(if (AppLock.locked.value) 1f else 0f) }
    val opening = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(AppLock.locked.value) }
    var animateIn by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(locked) {
        if (locked) {
            opening.snapTo(0f)
            val from = AppLock.takeOrigin()
            val animate = AppVisibility.visible.value
            origin = if (animate) from else null
            animateIn = animate
            shown = true
            when {
                !animate -> presence.snapTo(1f)
                from != null -> {
                    presence.snapTo(0f)
                    presence.animateTo(1f, tween(ENTER_MILLIS, easing = LinearEasing))
                }
                else -> {
                    presence.snapTo(0f)
                    presence.animateTo(1f, tween(SOFT_ENTER_MILLIS, easing = LinearEasing))
                }
            }
        } else if (shown) {
            opening.animateTo(1f, tween(OPEN_MILLIS, easing = EaseOutCubic))
            animateIn = false
            origin = null
            presence.animateTo(0f, tween(EXIT_MILLIS, easing = EaseOutCubic))
            shown = false
        }
    }

    val veiled by AppLock.veiled.collectAsStateWithLifecycle()
    val covered = shown && locked && presence.value >= 1f
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (covered || veiled) 0f else 1f }) { content() }
    if (veiled && !covered) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
    if (shown) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            TraceOverlay("Lock")
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
            SideEffect { window?.let { fillScreen(it, light) } }
            LockScreen(presence, opening, origin, animateIn, entering = locked)
        }
    }
}

@Suppress("DEPRECATION")
internal fun fillScreen(window: Window, light: Boolean) {
    window.setDimAmount(0f)
    window.setWindowAnimations(0)
    window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.statusBarColor = AndroidColor.TRANSPARENT
    window.navigationBarColor = AndroidColor.TRANSPARENT
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = light
        isAppearanceLightNavigationBars = light
    }
}

@Composable
private fun LockScreen(presence: Animatable<Float, *>, opening: Animatable<Float, *>, origin: Rect?, animateIn: Boolean, entering: Boolean) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val visible by AppVisibility.visible.collectAsStateWithLifecycle()
    val biometric by AppLock.biometric.collectAsStateWithLifecycle()
    val biometricReady = remember(biometric) { biometric && pw.komet.app.core.security.Biometrics.available(context) }
    val reason = stringResource(R.string.lock_biometric_reason)
    val cancel = stringResource(R.string.passcode_cancel)
    var slot by remember { mutableStateOf<Rect?>(null) }

    fun promptBiometric() {
        if (!biometricReady || !AppLock.locked.value) return
        scope.launch { AppLock.unlockWithBiometric(context, reason, cancel) }
    }
    LaunchedEffect(visible, biometricReady) {
        if (!visible || !biometricReady) return@LaunchedEffect
        delay(350)
        promptBiometric()
    }

    val flying = origin != null && entering && presence.value < 1f
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
            .graphicsLayer { alpha = if (entering) 1f else presence.value },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (animateIn) EaseOutCubic.within(presence.value, 0f, 0.45f) else 1f }
                .background(
                    Brush.verticalGradient(
                        listOf(cs.primary.copy(alpha = 0.08f).compositeOver(cs.surface), cs.surface, cs.surfaceContainerLow),
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .graphicsLayer {
                    val shown = if (animateIn) EaseOutCubic.within(presence.value, 0.3f, 1f) else 1f
                    alpha = shown
                    translationY = size.height * 0.04f * (1f - shown)
                    val out = opening.value
                    scaleX = 1f + out * 0.03f
                    scaleY = 1f + out * 0.03f
                },
        ) {
            PasscodePrompt(
                credential = AppLock.credential,
                onSubmit = AppLock::unlockWithPin,
                onBiometric = if (biometricReady) ::promptBiometric else null,
                header = {
                    Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(72.dp)
                                .onGloballyPositioned { slot = it.boundsInRoot() },
                        ) {
                            if (!flying) LockGlyph(1f - opening.value, cs.primary, cs.surface, Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.height(30.dp))
                        Text(
                            stringResource(R.string.lock_title),
                            color = cs.onSurface,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.W600,
                            fontFamily = UnboundedFontFamily,
                        )
                    }
                },
            )
        }
        val from = origin
        val to = slot
        if (flying && from != null && to != null) {
            val value = presence.value
            val t = EaseInOutCubic.within(value, 0f, 0.75f)
            val rect = Rect(
                lerp(from.left, to.left, t),
                lerp(from.top, to.top, t),
                lerp(from.right, to.right, t),
                lerp(from.bottom, to.bottom, t),
            )
            LockGlyph(
                closed = EaseOutBack.within(value, 0.55f, 1f),
                color = lerp(cs.outline, cs.primary, t),
                holeColor = cs.surface,
                modifier = Modifier
                    .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                    .size(with(density) { rect.width.toDp() }),
            )
        }
    }
}
