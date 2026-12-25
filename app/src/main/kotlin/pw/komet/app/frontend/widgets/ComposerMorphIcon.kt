package pw.komet.app.frontend.widgets

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty

enum class ComposerAction { Mic, Videocam, Send, Stickers, Keyboard }

private val Morphs = mapOf(
    (ComposerAction.Mic to ComposerAction.Videocam) to "lottie/ic_mic_to_videocam.json",
    (ComposerAction.Videocam to ComposerAction.Mic) to "lottie/ic_videocam_to_mic.json",
    (ComposerAction.Mic to ComposerAction.Send) to "lottie/ic_mic_to_send.json",
    (ComposerAction.Videocam to ComposerAction.Send) to "lottie/ic_videocam_to_send.json",
    (ComposerAction.Send to ComposerAction.Mic) to "lottie/ic_send_to_mic.json",
    (ComposerAction.Send to ComposerAction.Videocam) to "lottie/ic_send_to_videocam.json",
    (ComposerAction.Stickers to ComposerAction.Keyboard) to "lottie/ic_face_to_keyboard.json",
    (ComposerAction.Keyboard to ComposerAction.Stickers) to "lottie/ic_keyboard_to_face.json",
)

private fun glyph(action: ComposerAction): Int = when (action) {
    ComposerAction.Mic -> Symbols.mic
    ComposerAction.Videocam -> Symbols.videocam
    ComposerAction.Send -> Symbols.send
    ComposerAction.Stickers -> Symbols.face
    ComposerAction.Keyboard -> Symbols.keyboard
}

/**
 * The composer's action icon, the original's `ComposerMorphIcon`: at rest it is the plain
 * symbol, and a change of action plays the matching Lottie morph once over 400 ms before
 * settling on the new symbol. All the morphs are loaded up front, as the original warms them,
 * so the first switch does not blink while its animation is read. The face and the keyboard
 * are the sticker button's pair.
 */
@Composable
fun ComposerMorphIcon(action: ComposerAction, color: Color, size: Dp = 24.dp) {
    val compositions = Morphs.mapValues { (_, asset) ->
        rememberLottieComposition(LottieCompositionSpec.Asset(asset)).value
    }
    var shown by remember { mutableStateOf(action) }
    var playing by remember { mutableStateOf<Pair<ComposerAction, ComposerAction>?>(null) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(action) {
        if (action == shown) return@LaunchedEffect
        val morph = shown to action
        shown = action
        if (compositions[morph] == null) {
            playing = null
            return@LaunchedEffect
        }
        playing = morph
        progress.snapTo(0f)
        progress.animateTo(1f, tween(MORPH_MILLIS, easing = LinearEasing))
        playing = null
    }
    val morph = playing?.let(compositions::get)
    if (morph == null) {
        SymbolIcon(glyph(shown), color = color, size = size)
        return
    }
    val tint = rememberLottieDynamicProperties(
        rememberLottieDynamicProperty(LottieProperty.COLOR, color.toArgb(), "**"),
        rememberLottieDynamicProperty(LottieProperty.STROKE_COLOR, color.toArgb(), "**"),
    )
    LottieAnimation(
        composition = morph,
        progress = { progress.value },
        dynamicProperties = tint,
        modifier = Modifier.size(size),
    )
}

/**
 * An icon that is crossed out and back by playing its Lottie forwards and backwards over
 * 320 ms — the original's `LottieSlashIcon`.
 */
@Composable
fun LottieSlashIcon(asset: String, slashed: Boolean, color: Color, size: Dp = 24.dp) {
    val composition by rememberLottieComposition(LottieCompositionSpec.Asset(asset))
    val progress = remember { Animatable(if (slashed) 1f else 0f) }
    LaunchedEffect(slashed) {
        progress.animateTo(if (slashed) 1f else 0f, tween(SLASH_MILLIS, easing = LinearEasing))
    }
    val tint = rememberLottieDynamicProperties(
        rememberLottieDynamicProperty(LottieProperty.COLOR, color.toArgb(), "**"),
        rememberLottieDynamicProperty(LottieProperty.STROKE_COLOR, color.toArgb(), "**"),
    )
    LottieAnimation(
        composition = composition,
        progress = { progress.value },
        dynamicProperties = tint,
        modifier = Modifier.size(size),
    )
}

private const val MORPH_MILLIS = 400
private const val SLASH_MILLIS = 320
