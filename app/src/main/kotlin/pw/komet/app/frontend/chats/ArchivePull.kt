package pw.komet.app.frontend.chats

import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseInQuad
import androidx.compose.animation.core.EaseOutQuint
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pw.komet.app.frontend.widgets.Haptics
import pw.komet.app.frontend.widgets.Symbols
import pw.komet.app.frontend.widgets.symbolsFamily
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The archive row's height, which a pull has to nearly reach. */
internal val ArchiveRowHeight = ArchivePullResistance.ROW.dp

/**
 * "Archive on pull", the original's `ArchivePullController` (itself Telegram's
 * `PullForegroundDrawable`): with the switch on, the all-chats page shows no archive row; a pull
 * down past the top of the list opens a growing cell — against a resistance that stiffens toward
 * the row's height and stops 72 dp past it — with a handle, its trail and "Swipe down…". Held
 * past 85 % of the row for 220 ms it arms (a tick, the arrow turns, the label swaps, the accent
 * spreads from the handle); released past 85 % after at least 200 ms it reveals: the cell
 * folds into the row's avatar over 465 ms with a small bounce while — at the same time, as
 * Telegram's `DialogsActivity` runs them together — the row takes its place at the top and
 * whatever was pulled past it springs back over max(100, 350 − 120 × share of 72 dp) ms. Scrolled away, the row hides
 * again. In Compose the list cannot over-scroll, so the pull is taken from the leftover of the
 * list's own drag through [connection] and the list is moved down by [pull] in a layer.
 */
@Stable
internal class ArchivePullState(
    private val density: Density,
    private val scope: CoroutineScope,
    private val view: View,
) {
    /**
     * How far the list is moved down in px: the cell's height while it is pulled out; once
     * revealed, what was pulled past the row, springing back to 0 as the cell folds.
     */
    var pull by mutableFloatStateOf(0f)
        private set
    var revealed by mutableStateOf(false)
        private set
    var armed by mutableStateOf(false)
        private set
    var enabled = false

    val arrow = Animatable(0f)
    val label = Animatable(0f)
    val accentIn = Animatable(0f)
    val accentOut = Animatable(1f)
    val settle = Animatable(1f)
    var colorized by mutableStateOf(false)
        private set

    /** True while the revealed row still shows the cell folding into its avatar. */
    val settling: Boolean get() = revealed && settle.value < 1f

    private var startedAt = 0L
    private var release: Job? = null
    private val rowPx get() = with(density) { ArchiveRowHeight.toPx() }
    private var revealRequest: (() -> Unit)? = null

    /** Called when the row must enter the list, in the same frame, so the list can keep it in view. */
    fun onReveal(block: () -> Unit) {
        revealRequest = block
    }

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || pull <= 0f || available.y >= 0f) return Offset.Zero
            val taken = min(pull, -available.y)
            track(pull - taken)
            return Offset(0f, -taken)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || !enabled || revealed || available.y <= 0f) return Offset.Zero
            release?.cancel()
            val pulledDp = pull / density.density
            track(pull + ArchivePullResistance.resisted(pulledDp, available.y / density.density) * density.density)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (pull <= 0f) return Velocity.Zero
            finish()
            return available
        }
    }

    /** Back to the plain list: the setting went off, the archive emptied, or the row scrolled away. */
    fun hide() {
        release?.cancel()
        revealed = false
        armed = false
        pull = 0f
        startedAt = 0L
        resetVisuals()
    }

    private fun track(next: Float) {
        pull = max(0f, next)
        val pulledDp = pull / density.density
        if (pulledDp < PULL_START) {
            startedAt = 0L
            setArmed(false, haptic = true)
            return
        }
        if (startedAt == 0L) startedAt = System.currentTimeMillis()
        setArmed(ready(ARM_DELAY_MILLIS), haptic = true)
    }

    private fun ready(minMillis: Long): Boolean =
        pull / rowPx > SNAP_FRACTION && startedAt != 0L && System.currentTimeMillis() - startedAt >= minMillis

    private fun setArmed(value: Boolean, haptic: Boolean) {
        if (armed == value) return
        armed = value
        if (haptic) Haptics.tap(view)
        animateArm(value)
    }

    private fun finish() {
        if (!ready(MIN_PULL_MILLIS)) {
            setArmed(false, haptic = false)
            springBack()
            return
        }
        if (!armed) Haptics.tap(view)
        armed = true
        animateArm(true)
        release = scope.launch {
            settle.snapTo(0f)
            val extra = pull - rowPx
            revealed = true
            pull = extra
            revealRequest?.invoke()
            launch { settle.animateTo(1f, tween(SETTLE_MILLIS, easing = LinearEasing)) }
            val overscroll = with(density) { MAX_OVERSCROLL.toPx() }
            val millis = max(MIN_BACK_MILLIS, (MAX_BACK_MILLIS - BACK_SPREAD_MILLIS * (abs(extra) / overscroll)).toInt())
            Animatable(extra).animateTo(0f, tween(millis, easing = EaseOutQuint)) { pull = value }
        }
    }

    private fun springBack() {
        release = scope.launch {
            Animatable(pull).animateTo(0f, tween(BACK_MILLIS, easing = EaseOutQuint)) { pull = value }
            startedAt = 0L
            resetVisuals()
        }
    }

    private fun animateArm(value: Boolean) {
        scope.launch { arrow.animateTo(if (value) 1f else 0f, tween(250, easing = EaseInOut)) }
        scope.launch { label.animateTo(if (value) 1f else 0f, tween(170)) }
        if (colorized == value) return
        colorized = value
        scope.launch {
            val target = if (value) accentIn else accentOut
            target.snapTo(0f)
            target.animateTo(1f, tween(230, easing = EaseInQuad))
        }
    }

    private fun resetVisuals() {
        scope.launch {
            arrow.snapTo(0f)
            label.snapTo(0f)
            accentIn.snapTo(0f)
            accentOut.snapTo(1f)
            settle.snapTo(1f)
        }
        colorized = false
    }

    /**
     * Watches the list: the revealed row hides once it is behind the header AND the header has
     * folded all of its [headerCollapse] px — taken away any sooner, the list's depth shrinks by
     * the row and the header comes back down by as much. Read off the row's own place: the header
     * is taller than two chat rows, and "the first visible row is past the archive" hid it while it
     * was still on screen. The list keeps its first visible row by key, so nothing moves.
     */
    fun scrolledAway(list: LazyListState, headerCollapse: Float, rowKey: Any): Boolean {
        if (!revealed || settling) return false
        val items = list.layoutInfo.visibleItemsInfo
        if (items.isEmpty()) return false
        val row = items.firstOrNull { it.key == rowKey } ?: return items.first().index > 0
        return row.offset + row.size <= -headerCollapse
    }

    companion object {
        private const val SNAP_FRACTION = 0.85f
        private const val PULL_START = 4f
        private const val MIN_PULL_MILLIS = 200L
        private const val ARM_DELAY_MILLIS = 220L
        private const val MIN_BACK_MILLIS = 100
        private const val MAX_BACK_MILLIS = 350
        private const val BACK_SPREAD_MILLIS = 120f
        private val MAX_OVERSCROLL = 72.dp
        private const val BACK_MILLIS = 250
        const val SETTLE_MILLIS = 465

    }
}

/**
 * The pulled cell, or — over the revealed row while it settles — the cell folding into the
 * avatar: the original's `_ArchivePullPainter`.
 */
@Composable
internal fun ArchivePullForeground(
    state: ArchivePullState,
    measurer: TextMeasurer,
    pullLabel: String,
    releaseLabel: String,
    modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val idle = Palette(cs.surfaceContainerHighest, cs.onSurfaceVariant)
    val active = Palette(cs.primary, cs.onPrimary)
    val style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.W600, textAlign = TextAlign.Center)
    Canvas(modifier) {
        val settle = state.settle.value
        val collapse = if (state.revealed) EaseOutQuint.transform(min(1f, settle * ArchivePullState.SETTLE_MILLIS / COLLAPSE_MILLIS)) else 0f
        val bounce = if (state.revealed) bounceAt(settle * ArchivePullState.SETTLE_MILLIS) else 0f
        val handleX = HANDLE_X.dp.toPx()
        val handle = Offset(handleX, size.height - HANDLE_MARGIN.dp.toPx() - HANDLE_RADIUS.dp.toPx())
        val avatar = Offset(handleX, size.height - ArchiveRowHeight.toPx() / 2f)
        val appear = (size.height / HANDLE_EXTENT.dp.toPx()).coerceIn(0f, 1f)
        val center = lerp(handle, avatar, collapse)
        val shape = Path().apply {
            if (collapse > 0f) {
                val radius = AVATAR_RADIUS.dp.toPx() * (1f + bounce) + (size.width - AVATAR_RADIUS.dp.toPx()) * (1f - collapse)
                addOval(Rect(avatar, radius))
            } else {
                addRect(Rect(Offset.Zero, size))
            }
        }
        clipRect {
            clipPath(shape) {
                layer(idle, handle, appear, collapse, state, measurer, pullLabel, releaseLabel, style)
                accentRegion(state, center, size.width)?.let { region ->
                    clipPath(region) { layer(active, handle, appear, collapse, state, measurer, pullLabel, releaseLabel, style) }
                }
            }
        }
        if (collapse > 0f) {
            val scale = GLYPH_START_SCALE + (1f - GLYPH_START_SCALE) * collapse + bounce
            val glyph = measurer.measure(
                ArchiveGlyph,
                TextStyle(color = cs.onPrimary, fontSize = GLYPH_SIZE.dp.toSp(), fontFamily = symbolsFamily(fill = false, weight = 500)),
            )
            translate(center.x, center.y) {
                scale(scale, pivot = Offset.Zero) {
                    drawText(glyph, topLeft = Offset(-glyph.size.width / 2f, -glyph.size.height / 2f))
                }
            }
        }
    }
}

private data class Palette(val background: Color, val foreground: Color)

private fun DrawScope.layer(
    palette: Palette,
    handle: Offset,
    appear: Float,
    collapse: Float,
    state: ArchivePullState,
    measurer: TextMeasurer,
    pullLabel: String,
    releaseLabel: String,
    style: TextStyle,
) {
    drawRect(palette.background)
    val radius = HANDLE_RADIUS.dp.toPx()
    val margin = HANDLE_MARGIN.dp.toPx()
    if (size.height > HANDLE_EXTENT.dp.toPx()) {
        val fade = 1f - min(1f, collapse * 2f)
        drawRoundRect(
            color = palette.foreground.copy(alpha = palette.foreground.alpha * TRAIL_ALPHA * fade),
            topLeft = Offset(handle.x - radius, margin),
            size = Size(radius * 2f, size.height - margin * 2f),
            cornerRadius = CornerRadius(radius),
        )
    }
    if (collapse == 0f) {
        drawCircle(palette.foreground.copy(alpha = palette.foreground.alpha * appear), radius, handle)
        val unit = 1.dp.toPx()
        translate(handle.x, handle.y) {
            rotate(180f * (1f - EaseInOut.transform(state.arrow.value)), pivot = Offset.Zero) {
                translate(-ARROW_CENTER_X * unit, -ARROW_CENTER_Y * unit) {
                    scale(unit, pivot = Offset.Zero) {
                        drawPath(ArrowPath, palette.background)
                        drawPath(ArrowPath, palette.background, style = Stroke(width = 1f))
                    }
                }
            }
        }
    }
    if (appear <= 0f) return
    val maxWidth = max(0f, size.width - 2f * (HANDLE_X.dp.toPx() + radius + LABEL_GAP.dp.toPx())).toInt()
    if (maxWidth <= 0) return
    val swap = state.label.value
    val swapping = swap > 0f && swap < 1f
    val shift = LABEL_SHIFT.dp.toPx()
    val centerX = size.width / 2f
    label(measurer, pullLabel, style, palette.foreground, (1f - swap) * appear, maxWidth,
        Offset(centerX, handle.y + shift * swap), if (swapping) 0.8f + 0.2f * (1f - swap) else 1f, Offset(centerX, handle.y + shift * 2f * swap))
    label(measurer, releaseLabel, style, palette.foreground, swap * appear, maxWidth,
        Offset(centerX, handle.y + shift * (1f - swap)), if (swapping) 0.9f + 0.1f * swap else 1f, Offset(centerX, handle.y - shift * (1f - swap)))
}

private fun DrawScope.label(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    color: Color,
    opacity: Float,
    maxWidth: Int,
    center: Offset,
    scale: Float,
    pivot: Offset,
) {
    if (opacity <= 0.01f) return
    val layout = measurer.measure(text, style.copy(color = color.copy(alpha = color.alpha * opacity.coerceIn(0f, 1f))), maxLines = 2, constraints = Constraints(maxWidth = maxWidth))
    scale(scale, pivot = pivot) {
        drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
    }
}

private fun accentRegion(state: ArchivePullState, center: Offset, width: Float): Path? {
    val reachIn = EaseInQuad.transform(state.accentIn.value)
    val reachOut = EaseInQuad.transform(state.accentOut.value)
    fun circle(reach: Float) = Path().apply { addOval(Rect(center, width * reach)) }
    if (state.revealed) return Path().apply { addRect(Rect(center, width * 2f)) }
    if (state.colorized) return if (reachIn > 0f) circle(reachIn) else null
    if (reachIn <= reachOut) return null
    if (reachOut <= 0f) return circle(reachIn)
    return circle(reachIn).apply {
        fillType = PathFillType.EvenOdd
        addOval(Rect(center, width * reachOut))
    }
}

private fun lerp(a: Offset, b: Offset, t: Float) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

private fun bounceAt(ms: Float): Float {
    val outStart = BOUNCE_IN_START + BOUNCE_IN
    return when {
        ms < BOUNCE_IN_START -> -0.05f
        ms < outStart -> 0.07f * EaseInOut.transform((ms - BOUNCE_IN_START) / BOUNCE_IN) - 0.05f
        else -> 0.02f * (1f - EaseInOut.transform(min(1f, (ms - outStart) / BOUNCE_OUT)))
    }
}

private val ArrowPath = Path().apply {
    moveTo(9f, 4.98f)
    lineTo(4.95f, 9f)
    lineTo(13.05f, 9f)
    close()
    addRect(Rect(7.56f, 8f, 10.44f, 11.1f))
}

private val ArchiveGlyph = String(Character.toChars(Symbols.archive))
private const val GLYPH_SIZE = 24f
private const val ARROW_CENTER_X = 9f
private const val ARROW_CENTER_Y = 8.04f
private const val ROW_INSET = 20f
private const val AVATAR_RADIUS = 24f
private const val HANDLE_RADIUS = 9f
private const val HANDLE_MARGIN = 8f
private const val HANDLE_EXTENT = HANDLE_RADIUS * 2 + HANDLE_MARGIN * 2
private const val HANDLE_X = ROW_INSET + AVATAR_RADIUS
private const val LABEL_GAP = 12f
private const val GLYPH_START_SCALE = 0.55f
private const val TRAIL_ALPHA = 0.4f
private const val LABEL_SHIFT = 8f
private const val COLLAPSE_MILLIS = 250f
private const val BOUNCE_IN_START = 180f
private const val BOUNCE_IN = 150f
private const val BOUNCE_OUT = 135f
