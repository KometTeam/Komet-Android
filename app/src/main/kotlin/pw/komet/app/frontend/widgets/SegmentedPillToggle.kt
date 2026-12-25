package pw.komet.app.frontend.widgets

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The original's `SegmentedPillToggle`: equal segments on a tinted pill, the chosen one under a
 * primary thumb that slides to it over 220 ms while the labels change colour over 180 ms.
 */
@Composable
fun SegmentedPillToggle(
    labels: List<String>,
    selected: Int,
    onChanged: (Int) -> Unit,
    segmentWidth: Dp = 88.dp,
    height: Dp = 34.dp,
) {
    val cs = MaterialTheme.colorScheme
    val pad = 3.dp
    val index = selected.coerceIn(0, labels.lastIndex)
    val thumb by animateDpAsState(segmentWidth * index, tween(220, easing = EaseOutCubic), label = "pillThumb")
    Box(
        Modifier
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(cs.surfaceContainerHighest.copy(alpha = 0.55f))
            .padding(pad),
    ) {
        Box(
            Modifier
                .offset(x = thumb)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape((height - pad * 2) / 2))
                .background(cs.primary),
        )
        Row {
            labels.forEachIndexed { position, label ->
                val color by animateColorAsState(
                    if (position == index) cs.onPrimary else cs.onSurfaceVariant,
                    tween(180),
                    label = "pillLabel",
                )
                Box(
                    Modifier
                        .width(segmentWidth)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onChanged(position) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.W600)
                }
            }
        }
    }
}
