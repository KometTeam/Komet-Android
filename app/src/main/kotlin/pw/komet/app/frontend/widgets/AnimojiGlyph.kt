package pw.komet.app.frontend.widgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import pw.komet.app.data.animoji.Animoji
import pw.komet.app.frontend.LocalAccountSession

/** How a reaction is drawn. */
enum class AnimojiMotion {
    /** The server's still picture: message chips, settings grids. */
    Still,

    /** The looping picker animation: the quick row and the full picker. */
    Loop,

    /** The one-shot effect, then the still picture: a reaction just put on a message. */
    PlayOnce,
}

/**
 * The original's `AnimojiGlyph`: a reaction drawn with the server's own artwork (the `.webp`
 * picture, the picker's Lottie, the reaction's effect) instead of the system font's emoji, which
 * stays as the placeholder while those load and wherever the server has none. Lottie files are
 * fetched and cached by lottie-compose, pictures by Coil.
 */
@Composable
fun AnimojiGlyph(
    emoji: String,
    size: Dp,
    modifier: Modifier = Modifier,
    motion: AnimojiMotion = AnimojiMotion.Still,
    maxFps: Int = 60,
    artwork: Animoji? = null,
) {
    val source = artwork ?: run {
        val catalog by LocalAccountSession.current.animoji.reactions.collectAsStateWithLifecycle()
        remember(emoji, catalog) { catalog.find(emoji) }
    }
    val density = LocalDensity.current
    val fallback: @Composable () -> Unit = {
        Text(emoji, fontSize = with(density) { (size * 0.72f).toSp() })
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        val lottieUrl = when (motion) {
            AnimojiMotion.Still -> null
            AnimojiMotion.Loop -> source?.lottieUrl
            AnimojiMotion.PlayOnce -> source?.playUrl
        }
        var played by remember(emoji, motion) { mutableStateOf(false) }
        val still: @Composable () -> Unit = {
            val icon = source?.iconUrl
            if (icon == null) fallback() else AsyncImage(model = icon, contentDescription = emoji, modifier = Modifier.size(size))
        }
        if (lottieUrl == null || played) {
            still()
            return@Box
        }
        val composition by rememberLottieComposition(LottieCompositionSpec.Url(lottieUrl))
        val loop = motion == AnimojiMotion.Loop
        if (composition == null) {
            still()
        } else {
            ContentLottie(
                composition = composition,
                modifier = Modifier.size(size),
                iterations = if (loop) LottieConstants.IterateForever else 1,
                maxFps = maxFps,
                cacheKey = lottieUrl,
                onFinished = { played = true },
            )
        }
    }
}
