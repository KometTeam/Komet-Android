package pw.komet.app.frontend.lock

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInBack
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.SymbolIcon
import pw.komet.app.frontend.widgets.Symbols

private val GapX = 26.dp
private val GapY = 14.dp
val MaxKeySize = 76.dp
private val MinKeySize = 52.dp

/**
 * A passcode screen's two halves: what it says over the keypad, as the original lays it out — or,
 * on a screen too low for both (a phone turned sideways), side by side. Stacked, the keypad's last
 * rows ran off the bottom and the code could not be typed.
 */
@Composable
fun PasscodeArrangement(
    maxWidth: Dp,
    maxHeight: Dp,
    gapWeight: Float,
    info: @Composable ColumnScope.() -> Unit,
    keypad: @Composable (keySize: Dp) -> Unit,
) {
    if (maxWidth > maxHeight && maxHeight < SideBySideBelow) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, content = info)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { keypad(keySizeFor(maxHeight - 24.dp)) }
        }
        return
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(5f))
        info()
        Spacer(Modifier.weight(gapWeight))
        keypad(keySizeFor(maxHeight - 300.dp))
        Spacer(Modifier.height(40.dp))
    }
}

private val SideBySideBelow = 560.dp

/** The original's `PasscodeKeypad.keySizeFor`: four rows in what is left of the height. */
fun keySizeFor(availableHeight: Dp): Dp = (availableHeight / 4 - GapY).coerceIn(MinKeySize, MaxKeySize)

/** The original's `PasscodeDots`: one ring per digit, filled as typed, shaken red on [errorTick]. */
@Composable
fun PasscodeDots(length: Int, filled: Int, errorTick: Int, color: Color) {
    val error = MaterialTheme.colorScheme.error
    val shake = remember { Animatable(1f) }
    LaunchedEffect(errorTick) {
        if (errorTick == 0) return@LaunchedEffect
        shake.snapTo(0f)
        shake.animateTo(1f, tween(420, easing = LinearEasing))
    }
    val failing = shake.value < 1f
    Row(
        Modifier.offset {
            val t = shake.value
            IntOffset((sin(t * PI * 6).toFloat() * 14.dp.toPx() * (1f - t)).roundToInt(), 0)
        },
    ) {
        repeat(length) { i ->
            val on = i < filled
            val dot by animateDpAsState(if (on) 16.dp else 14.dp, tween(110, easing = EaseOutBack), label = "dot")
            val tint = if (failing) error else color
            Box(Modifier.padding(horizontal = 11.dp).size(16.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(dot)
                        .background(if (on) tint else Color.Transparent, CircleShape)
                        .border(2.dp, tint, CircleShape),
                )
            }
        }
    }
}

/** The original's `PasscodeKeypad`: 1–9, then biometrics (or a gap), 0 and backspace. */
@Composable
fun PasscodeKeypad(
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    enabled: Boolean,
    canErase: Boolean,
    keySize: Dp,
    onBiometric: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val scale = keySize / MaxKeySize
    val opacity by animateFloatAsState(if (enabled) 1f else 0.35f, tween(200), label = "padOpacity")
    Column(Modifier.graphicsLayer { alpha = opacity }) {
        listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9)).forEach { row ->
            Row { row.forEach { DigitKey(it, keySize, scale, enabled, onDigit) } }
        }
        Row {
            if (onBiometric == null) {
                Spacer(Modifier.size(keySize + GapX, keySize + GapY))
            } else {
                PadKey(keySize, enabled = true, background = null, onTap = onBiometric) {
                    SymbolIcon(Symbols.fingerprint, color = cs.primary, size = 32.dp * scale)
                }
            }
            DigitKey(0, keySize, scale, enabled, onDigit)
            PadKey(keySize, enabled = enabled && canErase, background = null, onTap = onBackspace) {
                SymbolIcon(Symbols.backspace, color = cs.onSurfaceVariant, size = 28.dp * scale)
            }
        }
    }
}

@Composable
private fun DigitKey(value: Int, keySize: Dp, scale: Float, enabled: Boolean, onDigit: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    PadKey(keySize, enabled, background = cs.surfaceContainerHigh, onTap = { onDigit(value) }) {
        Text("$value", color = cs.onSurface, fontSize = 30.sp * scale, fontWeight = FontWeight.W500, lineHeight = 30.sp * scale)
    }
}

/**
 * The original's `_PadKey`: it answers on the press itself, not the release, sinking 16 % in
 * 60 ms and springing back over 280 ms once let go.
 */
@Composable
private fun PadKey(size: Dp, enabled: Boolean, background: Color?, onTap: () -> Unit, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val depth = remember { Animatable(0f) }
    val currentEnabled by rememberUpdatedState(enabled)
    val currentTap by rememberUpdatedState(onTap)
    val rest = background ?: cs.primary.copy(alpha = 0f)
    val pressed = if (background == null) cs.primary.copy(alpha = 0.16f) else cs.primary.copy(alpha = 0.34f).compositeOver(background)
    Box(
        Modifier
            .size(size + GapX, size + GapY)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!currentEnabled) return@awaitEachGesture
                    down.consume()
                    Haptics.tap(view)
                    currentTap()
                    var sink: Job? = scope.launch { depth.animateTo(1f, tween(60, easing = EaseOut)) }
                    waitForUpOrCancellation()
                    scope.launch {
                        sink?.join()
                        sink = null
                        depth.animateTo(0f, tween(280, easing = EaseInBack))
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size)
                .graphicsLayer {
                    val d = depth.value
                    scaleX = 1f - d * 0.16f
                    scaleY = 1f - d * 0.16f
                }
                .drawBehind { drawCircle(lerp(rest, pressed, depth.value.coerceIn(0f, 1f))) },
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}
