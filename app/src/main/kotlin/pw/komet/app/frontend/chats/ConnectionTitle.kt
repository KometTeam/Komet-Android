package pw.komet.app.frontend.chats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pw.komet.app.R
import pw.komet.app.backend.session.ConnectionStatus
import pw.komet.app.backend.session.connectionStatus
import pw.komet.app.ui.theme.UnboundedFontFamily
import kotlin.math.PI
import kotlin.math.cos

/**
 * The chat list's title, which gives way to the state of the connection the way Telegram's
 * action bar does (`ActionBar.setTitleOverlayText`): the new line drops in from 20dp above while
 * the old one sinks 20dp and fades, over 220 ms, and the "..." of a status breathes —
 * `EllipsizeSpanAnimator`'s dots appear one by one and fade out together.
 */
@Composable
fun ConnectionTitle(color: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val flow = remember(context) { connectionStatus(context) }
    val status by flow.collectAsStateWithLifecycle(ConnectionStatus.Connected)
    val shift = with(LocalDensity.current) { 20.dp.roundToPx() }
    AnimatedContent(
        targetState = status,
        transitionSpec = {
            (slideInVertically(tween(SWAP_MILLIS, easing = AccelerateDecelerate)) { -shift } +
                fadeIn(tween(SWAP_MILLIS, easing = AccelerateDecelerate))) togetherWith
                (slideOutVertically(tween(SWAP_MILLIS, easing = AccelerateDecelerate)) { shift } +
                    fadeOut(tween(SWAP_MILLIS, easing = AccelerateDecelerate)))
        },
        contentAlignment = Alignment.CenterStart,
        modifier = modifier,
        label = "connectionTitle",
    ) { shown ->
        val text = when (shown) {
            ConnectionStatus.WaitingForNetwork -> stringResource(R.string.connection_waiting_for_network)
            ConnectionStatus.Connecting -> stringResource(R.string.connection_connecting)
            ConnectionStatus.Updating -> stringResource(R.string.connection_updating)
            ConnectionStatus.Connected -> "Komet"
        }
        if (shown == ConnectionStatus.Connected) TitleText(text, color) else EllipsizedTitle(text, color)
    }
}

@Composable
private fun EllipsizedTitle(text: String, color: Color) {
    val dots = text.indexOf("...")
    if (dots < 0) {
        TitleText(text, color)
        return
    }
    val clock = rememberInfiniteTransition(label = "ellipsis").animateFloat(
        initialValue = 0f,
        targetValue = ELLIPSIS_PERIOD,
        animationSpec = infiniteRepeatable(tween(ELLIPSIS_PERIOD.toInt(), easing = LinearEasing), RepeatMode.Restart),
        label = "ellipsisClock",
    )
    Row {
        TitleText(text.substring(0, dots), color)
        for (dot in 0 until 3) {
            Box(Modifier.graphicsLayer { alpha = dotAlpha(clock.value, dot) }) { TitleText(".", color) }
        }
        if (dots + 3 < text.length) TitleText(text.substring(dots + 3), color)
    }
}

@Composable
private fun TitleText(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 20.sp,
        fontWeight = FontWeight.W600,
        fontFamily = UnboundedFontFamily,
        maxLines = 1,
    )
}

private fun dotAlpha(time: Float, dot: Int): Float {
    val appear = dot * 150f
    return when {
        time < appear -> 0f
        time < appear + 300f -> Standard.transform((time - appear) / 300f)
        time < 1000f -> 1f
        time < 1400f -> 1f - Standard.transform((time - 1000f) / 400f)
        else -> 0f
    }
}

private val Standard = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
private val AccelerateDecelerate = Easing { (cos((it + 1f) * PI) / 2f).toFloat() + 0.5f }
private const val SWAP_MILLIS = 220
private const val ELLIPSIS_PERIOD = 1700f
