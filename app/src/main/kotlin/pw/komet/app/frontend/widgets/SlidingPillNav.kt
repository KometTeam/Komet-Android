package pw.komet.app.frontend.widgets

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filter

data class PillNavItem(
    val icon: Int,
    val label: String,
    val lottieAsset: String? = null,
)

val NavEaseOutCubic = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)

/**
 * Telegram's tab switch (`ViewPagerActivity.getManualScrollDuration` on `EASE_OUT_QUINT`): a tap
 * on a tab moves the pages and the pill over 320 ms, fast off the mark and long in settling.
 */
val NavEaseOutQuint = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
const val NavSwitchMillis = 320
private const val ActiveWeight = 2.2f

/**
 * How wide a bar of [count] tabs wants to be: a tab's share, as a phone of about 410 dp gives
 * four of them, with the open one [ActiveWeight] times that — never wider than [available]. A
 * bar of two is short and centred, and a tablet's is not stretched across the whole screen.
 */
fun pillNavWidth(count: Int, available: Dp): Dp =
    minOf(available, PillTabUnit * ((count - 1).coerceAtLeast(0) + ActiveWeight))

private val PillTabUnit = 75.dp

@Composable
fun SlidingPillNav(
    items: List<PillNavItem>,
    position: () -> Float,
    navInnerWidth: Dp,
    onTap: (Int) -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 20.dp,
    labelGap: Dp = 4.dp,
    backgroundColor: Color? = null,
    borderColor: Color? = null,
    /** The attachment sheet shows only the current label while the user drags its pager. */
    animateLabel: Boolean = true,
    selectedIcon: Int? = null,
) {
    val cs = MaterialTheme.colorScheme
    val totalWeight = (items.size - 1) + ActiveWeight
    // On narrow bars, give up label space before shrinking the other tabs' touch targets.
    // Each tab leaves 0.5 dp between cells below.
    val minSlotWidth = minOf(48.5.dp, navInnerWidth / items.size)
    val inactiveWidth = maxOf(navInnerWidth / totalWeight, minSlotWidth)
    val activeWidth = navInnerWidth - inactiveWidth * (items.size - 1)
    val maxIndex = items.size - 1
    val visualSel by remember(position, maxIndex) {
        derivedStateOf { position().roundToInt().coerceIn(0, maxIndex) }
    }

    Box(
        modifier = modifier
            .height(68.dp)
            .shadow(
                elevation = 12.dp,
                shape = RoundedCornerShape(34.dp),
                spotColor = Color.Black.copy(alpha = 0.5f),
                ambientColor = Color.Black.copy(alpha = 0.5f),
            )
            .clip(RoundedCornerShape(34.dp))
            .background(backgroundColor ?: cs.surfaceContainerHigh)
            .let {
                if (borderColor == null) {
                    it
                } else {
                    it.border(0.5.dp, borderColor, RoundedCornerShape(34.dp))
                }
            }
            .padding(horizontal = 2.dp),
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset((inactiveWidth * position() + 4.dp).roundToPx(), 0) }
                .padding(vertical = 8.dp)
                .width((activeWidth - 8.dp).coerceAtLeast(0.dp))
                .height(52.dp)
                .background(cs.primary, RoundedCornerShape(26.dp)),
        )
        Row(Modifier.selectableGroup()) {
            items.forEachIndexed { index, item ->
                val selected = index == visualSel
                val active = index == (selectedIcon ?: visualSel)
                val contentColor = if (selected) cs.onPrimary else cs.onSurface
                Box(
                    modifier = Modifier
                        .layout { measurable, constraints ->
                            val fraction = (1f - abs(position() - index)).coerceIn(0f, 1f)
                            val width = inactiveWidth + (activeWidth - inactiveWidth) * fraction - 0.5.dp
                            val px = width.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
                            val child = measurable.measure(constraints.copy(minWidth = px, maxWidth = px))
                            layout(child.width, child.height) { child.placeRelative(0, 0) }
                        }
                        .height(68.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .semantics { contentDescription = item.label }
                        .selectable(
                            selected = active,
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onTap(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
                        if (item.lottieAsset != null) {
                            AnimatedLottieIcon(
                                asset = item.lottieAsset,
                                color = contentColor,
                                size = iconSize,
                                active = active,
                            )
                        } else {
                            SymbolIcon(
                                codepoint = item.icon,
                                color = contentColor,
                                size = iconSize,
                                fill = true,
                            )
                        }
                        if (animateLabel || selected) {
                            val labelModifier = if (animateLabel) {
                                Modifier.revealTabLabel(activeWidth - iconSize) {
                                    (1f - abs(position() - index)).coerceIn(0f, 1f)
                                }
                            } else Modifier
                            Row(labelModifier, verticalAlignment = Alignment.CenterVertically) {
                                Spacer(Modifier.width(labelGap))
                                Text(
                                    text = item.label,
                                    color = cs.onPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.W600,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Give the label its resting line length, then reveal that line and its gap together. */
private fun Modifier.revealTabLabel(fullWidth: Dp, fraction: () -> Float): Modifier =
    clipToBounds().layout { measurable, constraints ->
        val label = measurable.measure(Constraints(maxWidth = fullWidth.roundToPx().coerceAtLeast(0)))
        val widthPx = (label.width * fraction()).roundToInt().coerceIn(0, constraints.maxWidth)
        layout(widthPx, label.height) { label.placeRelative(0, 0) }
    }.graphicsLayer { alpha = fraction() }

@Composable
fun AnimatedLottieIcon(
    asset: String,
    color: Color,
    size: Dp,
    active: Boolean,
) {
    val composition by rememberLottieComposition(LottieCompositionSpec.Asset(asset))
    val progress = remember(asset) { Animatable(0f) }
    val selected by rememberUpdatedState(active)
    LaunchedEffect(composition) {
        val duration = composition?.duration?.toInt() ?: return@LaunchedEffect
        // The last frame is the resting pose. Finish the gesture even if another tab is tapped.
        snapshotFlow { selected }.filter { it }.collect {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(duration, easing = LinearEasing))
        }
    }
    val dynamicProperties = rememberLottieDynamicProperties(
        rememberLottieDynamicProperty(LottieProperty.COLOR, color.toArgb(), "**"),
        rememberLottieDynamicProperty(LottieProperty.STROKE_COLOR, color.toArgb(), "**"),
    )
    LottieAnimation(
        composition = composition,
        progress = { progress.value },
        dynamicProperties = dynamicProperties,
        modifier = Modifier.size(size),
    )
}
