package pw.komet.app.frontend.chats.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * The original's `ShimmerLoading`, shown while a chat with nothing stored waits for its first
 * page: eight ghost rows — an avatar, a name line and a bubble, every third with a picture
 * and every second with reactions — fading between 0.3 and 0.7 over 1.5 s. It starts 150 ms
 * late, as the original's does, so a chat that answers at once never flashes it.
 */
@Composable
internal fun ChatLoadingShimmer(modifier: Modifier = Modifier) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(START_DELAY_MILLIS)
        started = true
    }
    if (!started) return
    val placeholder = MaterialTheme.colorScheme.surfaceContainerHighest
    val shimmer by rememberInfiniteTransition(label = "chatShimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(CYCLE_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "chatShimmerValue",
    )
    Column(modifier.padding(16.dp).graphicsLayer { alpha = 0.3f + 0.4f * shimmer }) {
        repeat(ROWS) { index ->
            Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(placeholder))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Bar(width = (60 + index * 15 % 50).dp, height = 10.dp, radius = 5.dp)
                    Spacer(Modifier.height(6.dp))
                    Bar(width = (120 + index * 25 % 80).dp, height = 32.dp, radius = 10.dp)
                    if (index % 3 == 0) {
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)).background(placeholder))
                    }
                    if (index % 2 == 0) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(3) { Bar(width = 32.dp, height = 16.dp, radius = 8.dp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Bar(width: Dp, height: Dp, radius: Dp) {
    Box(
        Modifier
            .size(width, height)
            .clip(RoundedCornerShape(radius))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

private const val ROWS = 8
private const val CYCLE_MILLIS = 1500
private const val START_DELAY_MILLIS = 150L
