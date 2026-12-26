package pw.komet.app.frontend.lock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.launch
import pw.komet.app.R
import pw.komet.app.core.security.AppLock
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.ui.theme.UnboundedFontFamily

private const val REVEAL_MILLIS = 560
private const val PANEL_MILLIS = 400
private const val BACK_MILLIS = 480
private const val REVEAL_SHARE = REVEAL_MILLIS.toFloat() / (REVEAL_MILLIS + PANEL_MILLIS)

/** Where something about to be gated was last pressed, in root coordinates. */
fun Modifier.pressOrigin(onPress: (Offset) -> Unit): Modifier = composed {
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    this
        .onGloballyPositioned { coordinates = it }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                coordinates?.takeIf { it.isAttached }?.let { onPress(it.localToRoot(down.position)) }
            }
        }
}

@Stable
class ArchiveGateState {
    internal var request by mutableStateOf<Pair<Offset?, () -> Unit>?>(null)

    /** The original's `pushPastArchiveLock`: straight to [destination] while unlocked, else past the gate. */
    fun open(origin: Offset?, destination: () -> Unit) {
        val lock = AppLock.archive
        lock.expireIfDue()
        if (!lock.locked.value) destination() else request = origin to destination
    }
}

@Composable
fun rememberArchiveGate(): ArchiveGateState = remember { ArchiveGateState() }

/**
 * The original's archive gate: a disc of the surface grows from where the archive was tapped
 * (560 ms) and the code prompt rises into it (400 ms); the right code opens the shackle and
 * lets the archive through. Deviation: the original draws the disc over a blurred snapshot of
 * the screen; here it is the plain surface, the original's own fallback.
 */
@Composable
fun ArchiveGate(state: ArchiveGateState) {
    val (origin, destination) = state.request ?: return
    val lock = AppLock.archive
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    val opening = remember { Animatable(0f) }
    var leaving by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        lock.retain()
        onDispose { lock.release() }
    }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(REVEAL_MILLIS + PANEL_MILLIS, easing = LinearEasing)) }

    fun close() {
        if (leaving) return
        leaving = true
        scope.launch {
            progress.animateTo(0f, tween(BACK_MILLIS, easing = LinearEasing))
            state.request = null
        }
    }

    suspend fun submit(pin: String): Boolean {
        val ok = lock.unlock(pin)
        if (ok) {
            leaving = true
            scope.launch {
                opening.animateTo(1f, tween(240, easing = EaseOutCubic))
                lock.handOver()
                destination()
                state.request = null
            }
        }
        return ok
    }

    Dialog(
        onDismissRequest = ::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val light = cs.surface.luminance() > 0.5f
        SideEffect { window?.let { fillScreen(it, light) } }
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                val t = EaseInOutCubic.transform((progress.value / REVEAL_SHARE).coerceIn(0f, 1f))
                if (t <= 0f) return@Canvas
                val center = origin ?: Offset(size.width / 2f, size.height / 2f)
                val dx = max(center.x, size.width - center.x)
                val dy = max(center.y, size.height - center.y)
                if (t >= 1f) drawRect(cs.surface) else drawCircle(cs.surface, sqrt(dx * dx + dy * dy) * t, center)
            }
            val panel = EaseOut.transform(((progress.value - REVEAL_SHARE) / (1f - REVEAL_SHARE)).coerceIn(0f, 1f))
            Column(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .graphicsLayer {
                        alpha = panel
                        translationY = size.height * 0.03f * (1f - panel)
                    }
                    .then(if (panel < 0.3f) Modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } } else Modifier),
            ) {
                Box(
                    Modifier
                        .padding(4.dp)
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = ::close),
                    contentAlignment = Alignment.Center,
                ) {
                    SymbolIcon(Symbols.arrow_back, color = cs.onSurface)
                }
                Box(Modifier.weight(1f)) {
                    PasscodePrompt(
                        credential = lock.credential,
                        onSubmit = ::submit,
                        header = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                LockGlyph(1f - opening.value, cs.primary, cs.surface, Modifier.size(72.dp))
                                Spacer(Modifier.height(30.dp))
                                Text(
                                    stringResource(R.string.archive_lock_prompt),
                                    color = cs.onSurface,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.W600,
                                    fontFamily = UnboundedFontFamily,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 24.dp),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

/** The original's `ArchiveLockBadge`: the padlock beside "Archive", open while it is unlocked. */
@Composable
fun ArchiveLockBadge() {
    val lock = AppLock.archive
    val enabled by lock.enabled.collectAsStateWithLifecycle()
    if (!enabled) return
    val locked by lock.locked.collectAsStateWithLifecycle()
    AnimatedContent(
        locked,
        transitionSpec = { (fadeIn(tween(220)) + scaleIn(tween(220))) togetherWith (fadeOut(tween(220)) + scaleOut(tween(220))) },
        label = "archiveBadge",
        modifier = Modifier.padding(start = 6.dp),
    ) {
        SymbolIcon(if (it) Symbols.lock else Symbols.lock_open_right, color = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp, weight = 500)
    }
}
